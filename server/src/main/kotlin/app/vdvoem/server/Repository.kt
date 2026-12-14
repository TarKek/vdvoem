package app.vdvoem.server

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

import java.sql.Connection
import javax.sql.DataSource

data class SyncDevice(val pairId: String, val deviceId: String, val preferencesTokenHash: String? = null)
data class RevokedDevice(val pairId: String, val cursor: Long)

class Repository(private val dataSource: DataSource) {

    fun authenticate(token: String): String? =
        dataSource.connection.use { connection ->
            connection.prepareStatement(
                "SELECT pair_id FROM devices WHERE token_hash = ?"
            ).use { statement ->
                statement.setString(1, Db.hash(token))
                statement.executeQuery().use { rows ->
                    if (rows.next()) rows.getString(1) else null
                }
            }
        }

    fun createPair(
        request: CreatePairRequest
    ): Triple<String, String, String> = dataSource.connection.use { connection ->
        connection.tx { tx ->
            val pairId = Db.newId()
            val inviteCode = Db.shortCode()
            val now = System.currentTimeMillis()
            tx.prepareStatement(
                """
                INSERT INTO pairs (id, name_a, name_b, since_millis, birthday_a, birthday_b,
                                   invite_code, updated_at, sync_cursor, revision)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, 1)
                """.trimIndent()
            ).use { statement ->
                statement.setObject(1, java.util.UUID.fromString(pairId))
                statement.setString(2, request.nameA)
                statement.setString(3, request.nameB)
                statement.setLong(4, request.sinceMillis)
                if (request.birthdayA != null) statement.setLong(5, request.birthdayA)
                else statement.setNull(5, java.sql.Types.BIGINT)
                if (request.birthdayB != null) statement.setLong(6, request.birthdayB)
                else statement.setNull(6, java.sql.Types.BIGINT)
                statement.setString(7, inviteCode)
                statement.setLong(8, now)
                statement.executeUpdate()
            }
            val token = addDevice(tx, pairId, request.deviceName)
            Triple(pairId, token, inviteCode)
        }
    }

    fun join(inviteCode: String): Pair<String, String>? = dataSource.connection.use { connection ->
        connection.tx { tx ->
            val pairId = tx.prepareStatement(
                "SELECT id FROM pairs WHERE invite_code = ? AND deleted_at IS NULL"
            ).use { statement ->
                statement.setString(1, inviteCode.trim().uppercase())
                statement.executeQuery().use { rows ->
                    if (rows.next()) rows.getString(1) else null
                }
            } ?: return@tx null
            pairId to addDevice(tx, pairId, "android")
        }
    }

    private fun addDevice(connection: Connection, pairId: String, deviceName: String): String {
        val token = Db.newToken()
        connection.prepareStatement(
            "INSERT INTO devices (id, pair_id, token_hash, name, created_at) VALUES (?, ?, ?, ?, ?)"
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(Db.newId()))
            statement.setObject(2, java.util.UUID.fromString(pairId))
            statement.setString(3, Db.hash(token))
            statement.setString(4, deviceName)
            statement.setLong(5, System.currentTimeMillis())
            statement.executeUpdate()
        }
        return token
    }

    fun currentCursor(pairId: String): Long = dataSource.connection.use { connection ->
        connection.prepareStatement("SELECT sync_cursor FROM pairs WHERE id = ?").use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.executeQuery().use { rows ->
                if (rows.next()) rows.getLong(1) else 0L
            }
        }
    }

    fun revokeDevice(token: String): Boolean = revokeDeviceWithPreferences(token) != null

    fun revokeDeviceWithPreferences(token: String): RevokedDevice? = dataSource.connection.use { connection ->
        connection.tx { tx ->
            val pairId = tx.prepareStatement("SELECT pair_id FROM devices WHERE token_hash = ?").use { statement ->
                statement.setString(1, Db.hash(token))
                statement.executeQuery().use { rows -> if (rows.next()) rows.getString(1) else null }
            } ?: return@tx null
            val cursor = tx.prepareStatement(
                "UPDATE pairs SET sync_cursor = sync_cursor + 1 WHERE id = ? RETURNING sync_cursor"
            ).use { statement ->
                statement.setObject(1, java.util.UUID.fromString(pairId))
                statement.executeQuery().use { rows -> check(rows.next()); rows.getLong(1) }
            }
            val leavingOwner = tx.prepareStatement(
                "DELETE FROM devices WHERE token_hash = ? RETURNING preferences_owner_device_id"
            ).use { statement ->
                statement.setString(1, Db.hash(token))
                statement.executeQuery().use { rows ->
                    if (!rows.next()) return@tx null
                    rows.getObject(1, java.util.UUID::class.java)
                }
            }
            if (leavingOwner != null) tx.revokeEntries(pairId, leavingOwner)
            // Leave может очистить только карточку подтверждённого владельца этого токена.
            // Стираем текст tombstone, чтобы оставшиеся токены получали только сигнал очистки.
            if (leavingOwner != null) tx.prepareStatement(
                """
                UPDATE partner_preferences SET sizes = '', shoe_size = '', treats = '', flowers = '', fragrances = '',
                    disliked_treats = '', disliked_flowers = '', disliked_fragrances = '', extra = '{}',
                    avoid = '', note = '', updated_at = GREATEST(updated_at + 1, ?),
                    deleted_at = GREATEST(updated_at + 1, ?), version = version + 1
                WHERE pair_id = ? AND owner_device_id = ?
                  AND (deleted_at IS NULL OR sizes <> '' OR shoe_size <> '' OR treats <> '' OR flowers <> ''
                    OR fragrances <> '' OR disliked_treats <> '' OR disliked_flowers <> ''
                    OR disliked_fragrances <> '' OR avoid <> '' OR note <> '' OR extra <> '{}')
                """.trimIndent()
            ).use { statement ->
                val now = System.currentTimeMillis()
                statement.setLong(1, now)
                statement.setLong(2, now)
                statement.setObject(3, java.util.UUID.fromString(pairId))
                statement.setObject(4, leavingOwner)
                statement.executeUpdate()
            }
            RevokedDevice(pairId, cursor)
        }
    }

    fun authenticateSyncDevice(token: String, claimedDeviceId: String, preferenceKey: String? = null): SyncDevice? =
        dataSource.connection.use { connection ->
            if (preferenceKey != null) {
                val owner = strictUuid(claimedDeviceId) ?: return@use null
                if (!Regex("[a-fA-F0-9]{64}").matches(preferenceKey)) return@use null
                return@use connection.tx { tx ->
                    val pairId = tx.prepareStatement(
                        """
                        SELECT d.pair_id FROM devices d JOIN pairs p ON p.id = d.pair_id
                        WHERE d.token_hash = ? AND (d.device_key = '' OR lower(d.device_key) = ?)
                          AND p.deleted_at IS NULL
                        FOR UPDATE OF d
                        """.trimIndent()
                    ).use { statement ->
                        statement.setString(1, Db.hash(token))
                        statement.setString(2, owner.toString())
                        statement.executeQuery().use { rows -> if (rows.next()) rows.getString(1) else null }
                    } ?: return@tx null
                    val reserved = tx.prepareStatement(
                        """
                        INSERT INTO preference_owner_bindings (pair_id, owner_device_id, secret_hash)
                        VALUES (?, ?, ?)
                        ON CONFLICT (pair_id, owner_device_id) DO UPDATE
                            SET secret_hash = preference_owner_bindings.secret_hash
                        WHERE preference_owner_bindings.secret_hash = EXCLUDED.secret_hash
                        RETURNING owner_device_id
                        """.trimIndent()
                    ).use { statement ->
                        statement.setObject(1, java.util.UUID.fromString(pairId))
                        statement.setObject(2, owner)
                        statement.setString(3, Db.hash(preferenceKey.lowercase()))
                        statement.executeQuery().use { it.next() }
                    }
                    if (!reserved) return@tx null
                    tx.prepareStatement(
                        "UPDATE devices SET device_key = ?, preferences_owner_device_id = ? WHERE token_hash = ?"
                    ).use { statement ->
                        statement.setString(1, claimedDeviceId)
                        statement.setObject(2, owner)
                        statement.setString(3, Db.hash(token))
                        statement.executeUpdate()
                    }
                    SyncDevice(pairId, claimedDeviceId, Db.hash(token))
                }
            }
            if (claimedDeviceId.isBlank()) {
                return@use connection.prepareStatement(
                    "SELECT pair_id, device_key FROM devices WHERE token_hash = ?"
                ).use { statement ->
                    statement.setString(1, Db.hash(token))
                    statement.executeQuery().use { rows ->
                        if (rows.next()) SyncDevice(rows.getString(1), "") else null
                    }
                }
            }
            connection.prepareStatement(
                """
                UPDATE devices SET device_key = ?
                WHERE token_hash = ? AND (device_key = '' OR device_key = ?)
                RETURNING pair_id, CASE WHEN EXISTS (
                    SELECT 1 FROM preference_owner_bindings b WHERE b.pair_id = devices.pair_id
                      AND b.owner_device_id::text = lower(devices.device_key)
                      AND b.owner_device_id IS DISTINCT FROM devices.preferences_owner_device_id
                  ) THEN '' ELSE device_key END
                """.trimIndent()
            ).use { statement ->
                statement.setString(1, claimedDeviceId)
                statement.setString(2, Db.hash(token))
                statement.setString(3, claimedDeviceId)
                statement.executeQuery().use { rows ->
                    if (rows.next()) SyncDevice(rows.getString(1), rows.getString(2)) else null
                }
            }
        }

    fun pull(
        pairId: String,
        since: Long,
        viewerDeviceId: String,
        preferencesTokenHash: String? = null
    ): ChangesDto = dataSource.connection.use { connection ->
        val pair = connection.prepareStatement(
            """
            SELECT id, name_a, name_b, since_millis, birthday_a, birthday_b, updated_at
            FROM pairs WHERE id = ? AND deleted_at IS NULL AND revision > ?
            """.trimIndent()
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.executeQuery().use { rows ->
                if (!rows.next()) null else PairDto(
                    id = rows.getString(1),
                    nameA = rows.getString(2),
                    nameB = rows.getString(3),
                    sinceMillis = rows.getLong(4),
                    birthdayA = rows.getLong(5).takeUnless { rows.wasNull() },
                    birthdayB = rows.getLong(6).takeUnless { rows.wasNull() },
                    updatedAt = rows.getLong(7)
                )
            }
        }

        val events = connection.prepareStatement(
            """
            SELECT id, title, date_millis, annual, updated_at, deleted_at
            FROM events WHERE pair_id = ? AND revision > ? ORDER BY updated_at
            """.trimIndent()
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        EventDto(
                            id = rows.getString(1),
                            title = rows.getString(2),
                            dateMillis = rows.getLong(3),
                            annual = rows.getBoolean(4),
                            updatedAt = rows.getLong(5),
                            deletedAt = rows.getLong(6).takeUnless { rows.wasNull() }
                        )
                    )
                }
            }
        }

        val wishes = connection.prepareStatement(
            """
            SELECT id, title, note, price_estimate, status, updated_at, deleted_at,
                   priority, url, surprise, owner_device_id, experience, steps
            FROM wishes WHERE pair_id = ? AND revision > ?
              AND (NOT surprise OR owner_device_id = ? OR was_public)
            ORDER BY updated_at
            """.trimIndent()
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.setString(3, viewerDeviceId)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        if (rows.getBoolean(10) && rows.getString(11) != viewerDeviceId) {
                            // Убираем из кэша ранее открытую версию, скрытое содержимое не передаём.
                            WishDto(rows.getString(1), "", status = "WANTED", updatedAt = rows.getLong(6), deletedAt = rows.getLong(6))
                        } else WishDto(
                            id = rows.getString(1),
                            title = rows.getString(2),
                            note = rows.getString(3),
                            priceEstimate = rows.getLong(4).takeUnless { rows.wasNull() },
                            status = rows.getString(5),
                            updatedAt = rows.getLong(6),
                            deletedAt = rows.getLong(7).takeUnless { rows.wasNull() },
                            priority = rows.getInt(8),
                            url = rows.getString(9).orEmpty(),
                            surprise = rows.getBoolean(10),
                            ownerDeviceId = rows.getString(11).orEmpty(),
                            experience = rows.getString(12), steps = rows.getString(13)
                        )
                    )
                }
            }
        }

        val gifts = connection.prepareStatement(
            """
            SELECT id, title, note, budget, status, updated_at, deleted_at, wish_id,
                   surprise, owner_device_id, bought_at, given_at
            FROM gifts WHERE pair_id = ? AND revision > ?
              AND (NOT surprise OR status = 'GIVEN' OR owner_device_id = ?)
            ORDER BY updated_at
            """.trimIndent()
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.setString(3, viewerDeviceId)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        GiftDto(
                            id = rows.getString(1), title = rows.getString(2), note = rows.getString(3),
                            budget = rows.getLong(4).takeUnless { rows.wasNull() }, status = rows.getString(5),
                            updatedAt = rows.getLong(6), deletedAt = rows.getLong(7).takeUnless { rows.wasNull() },
                            wishId = rows.getString(8).orEmpty().ifBlank { null },
                            surprise = rows.getBoolean(9),
                            ownerDeviceId = rows.getString(10).orEmpty(),
                            boughtAt = rows.getLong(11).takeUnless { rows.wasNull() },
                            givenAt = rows.getLong(12).takeUnless { rows.wasNull() }
                        )
                    )
                }
            }
        }

        val pokes = connection.prepareStatement(
            "SELECT id, text, created_at, updated_at, deleted_at FROM pokes WHERE pair_id = ? AND revision > ? ORDER BY updated_at"
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        PokeDto(
                            id = rows.getString(1), text = rows.getString(2), createdAt = rows.getLong(3),
                            updatedAt = rows.getLong(4), deletedAt = rows.getLong(5).takeUnless { rows.wasNull() }
                        )
                    )
                }
            }
        }

        val quizScores = connection.prepareStatement(
            "SELECT id, quiz_id, percent, passed_at, updated_at, deleted_at FROM quiz_scores WHERE pair_id = ? AND revision > ? ORDER BY updated_at"
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        QuizScoreDto(
                            id = rows.getString(1), quizId = rows.getString(2), percent = rows.getInt(3),
                            passedAt = rows.getLong(4), updatedAt = rows.getLong(5),
                            deletedAt = rows.getLong(6).takeUnless { rows.wasNull() }
                        )
                    )
                }
            }
        }

        val lessons = connection.prepareStatement(
            "SELECT id, subject, weekday, start_minute, end_minute, room, teacher, updated_at, deleted_at, textbook_by " +
                "FROM lessons WHERE pair_id = ? AND revision > ? ORDER BY weekday, start_minute"
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        LessonDto(
                            id = rows.getString(1), subject = rows.getString(2),
                            weekday = rows.getInt(3), startMinute = rows.getInt(4),
                            endMinute = rows.getInt(5), room = rows.getString(6),
                            teacher = rows.getString(7), updatedAt = rows.getLong(8),
                            deletedAt = rows.getLong(9).takeUnless { rows.wasNull() },
                            textbookBy = rows.getString(10) ?: ""
                        )
                    )
                }
            }
        }

        val tasks = connection.prepareStatement(
            "SELECT id, title, note, due_at, is_completed, created_by, created_at, updated_at, deleted_at, version " +
                "FROM tasks WHERE pair_id = ? AND revision > ? ORDER BY updated_at"
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        TaskDto(
                            id = rows.getString(1),
                            title = rows.getString(2).orEmpty(),
                            note = rows.getString(3).orEmpty(),
                            dueAt = rows.getLong(4).takeUnless { rows.wasNull() },
                            isCompleted = rows.getBoolean(5),
                            createdBy = rows.getString(6).orEmpty(),
                            createdAt = rows.getLong(7),
                            updatedAt = rows.getLong(8),
                            deletedAt = rows.getLong(9).takeUnless { rows.wasNull() },
                            version = rows.getLong(10).coerceAtLeast(1)
                        )
                    )
                }
            }
        }

        val cycleDays = connection.prepareStatement(
            "SELECT id, date_millis, period, flow, symptoms, mood, weight, note, updated_at, deleted_at " +
                "FROM cycle_days WHERE pair_id = ? AND revision > ? ORDER BY date_millis"
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        CycleDayDto(
                            id = rows.getString(1),
                            dateMillis = rows.getLong(2),
                            period = rows.getBoolean(3),
                            flow = rows.getString(4) ?: "NONE",
                            symptoms = rows.getArray(5).toStringList(),
                            mood = rows.getString(6).orEmpty(),
                            weight = rows.getFloat(7).takeUnless { rows.wasNull() },
                            note = rows.getString(8).orEmpty(),
                            updatedAt = rows.getLong(9),
                            deletedAt = rows.getLong(10).takeUnless { rows.wasNull() }
                        )
                    )
                }
            }
        }

        val cycleSettings = connection.prepareStatement(
            "SELECT id, cycle_length, period_length, updated_at, deleted_at " +
                "FROM cycle_settings WHERE pair_id = ? AND revision > ? ORDER BY updated_at"
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        CycleSettingsDto(
                            id = rows.getString(1),
                            cycleLength = rows.getInt(2),
                            periodLength = rows.getInt(3),
                            updatedAt = rows.getLong(4),
                            deletedAt = rows.getLong(5).takeUnless { rows.wasNull() }
                        )
                    )
                }
            }
        }

        val diaryEntries = connection.prepareStatement(
            "SELECT id, date_millis, mood, title, body, updated_at, deleted_at " +
                "FROM diary_entries WHERE pair_id = ? AND revision > ? ORDER BY updated_at"
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        DiaryDto(
                            id = rows.getString(1),
                            dateMillis = rows.getLong(2),
                            mood = rows.getString(3) ?: "CALM",
                            title = rows.getString(4).orEmpty(),
                            body = rows.getString(5).orEmpty(),
                            updatedAt = rows.getLong(6),
                            deletedAt = rows.getLong(7).takeUnless { rows.wasNull() }
                        )
                    )
                }
            }
        }

        val diaryReminders = connection.prepareStatement(
            "SELECT id, text, remind_at, done_at, updated_at, deleted_at " +
                "FROM diary_reminders WHERE pair_id = ? AND revision > ? ORDER BY remind_at"
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        DiaryReminderDto(
                            id = rows.getString(1),
                            text = rows.getString(2).orEmpty(),
                            remindAt = rows.getLong(3),
                            doneAt = rows.getLong(4).takeUnless { rows.wasNull() },
                            updatedAt = rows.getLong(5),
                            deletedAt = rows.getLong(6).takeUnless { rows.wasNull() }
                        )
                    )
                }
            }
        }

        val partnerPreferences = if (preferencesTokenHash == null) emptyList() else connection.prepareStatement(
            """
            SELECT p.id, p.pair_id, p.owner_device_id, p.sizes, p.treats, p.flowers,
                   p.fragrances, p.avoid, p.note, p.updated_at, p.deleted_at, p.version, p.shoe_size,
                   p.disliked_treats, p.disliked_flowers, p.disliked_fragrances, p.extra
            FROM partner_preferences p
            WHERE p.pair_id = ? AND p.revision > ?
              AND EXISTS (SELECT 1 FROM pairs current_pair
                          WHERE current_pair.id = p.pair_id AND current_pair.deleted_at IS NULL)
              AND EXISTS (SELECT 1 FROM devices viewer
                          WHERE viewer.pair_id = p.pair_id AND viewer.token_hash = ?
                            AND viewer.preferences_owner_device_id::text = lower(?)
                            AND lower(viewer.device_key) = lower(?))
              AND (p.deleted_at IS NOT NULL OR EXISTS (SELECT 1 FROM devices owner
                          WHERE owner.pair_id = p.pair_id AND owner.preferences_owner_device_id = p.owner_device_id))
            ORDER BY p.updated_at, p.id
            """.trimIndent()
        ).use { statement ->
            statement.setObject(1, java.util.UUID.fromString(pairId))
            statement.setLong(2, since)
            statement.setString(3, preferencesTokenHash)
            statement.setString(4, viewerDeviceId)
            statement.setString(5, viewerDeviceId)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(
                        PartnerPreferencesDto(
                            id = rows.getString(1),
                            pairId = rows.getString(2),
                            ownerDeviceId = rows.getString(3),
                            sizes = rows.getString(4),
                            treats = rows.getString(5),
                            flowers = rows.getString(6),
                            fragrances = rows.getString(7),
                            avoid = rows.getString(8),
                            note = rows.getString(9),
                            updatedAt = rows.getLong(10),
                            deletedAt = rows.getLong(11).takeUnless { rows.wasNull() },
                            version = rows.getLong(12),
                            shoeSize = rows.getString(13),
                            dislikedTreats = rows.getString(14),
                            dislikedFlowers = rows.getString(15),
                            dislikedFragrances = rows.getString(16),
                            extra = Json.decodeFromString<Map<String, String>>(rows.getString(17))
                        )
                    )
                }
            }
        }

        ChangesDto(
            pair = pair, events = events, wishes = wishes, gifts = gifts, pokes = pokes,
quizScores = quizScores, lessons = lessons, tasks = tasks, cycleDays = cycleDays,
            cycleSettings = cycleSettings, diaryEntries = diaryEntries,
            diaryReminders = diaryReminders, partnerPreferences = partnerPreferences,
            pairEntries = connection.pullEntries(pairId, viewerDeviceId, preferencesTokenHash, since)
        )
    }

    fun push(
        pairId: String,
        deviceId: String,
        changes: ChangesDto,
        preferencesTokenHash: String? = null
    ): Int = dataSource.connection.use { connection ->
        // Повторяем проверку identity на границе записи, даже если вызов пришёл не из HTTP.
        val preferencesError = validatePartnerPreferences(pairId, deviceId, changes.partnerPreferences)
        require(preferencesError == null) { preferencesError.orEmpty() }
        connection.tx { tx ->
            // Ревизия и строки изменяются атомарно; блокировка pairs сериализует push пары.
            tx.prepareStatement(
                "UPDATE pairs SET sync_cursor = sync_cursor + 1 WHERE id = ?"
            ).use { statement ->
                statement.setObject(1, java.util.UUID.fromString(pairId))
                check(statement.executeUpdate() == 1) { "pair not found" }
            }
            var applied = 0

            changes.pair?.let { pair ->
                applied += tx.prepareStatement(
                    """
                    UPDATE pairs SET name_a = ?, name_b = ?, since_millis = ?,
                                     birthday_a = ?, birthday_b = ?, updated_at = ?, revision = sync_cursor
                    WHERE id = ? AND updated_at < ?
                    """.trimIndent()
                ).use { statement ->
                    statement.setString(1, pair.nameA)
                    statement.setString(2, pair.nameB)
                    statement.setLong(3, pair.sinceMillis)
                    if (pair.birthdayA != null) statement.setLong(4, pair.birthdayA)
                    else statement.setNull(4, java.sql.Types.BIGINT)
                    if (pair.birthdayB != null) statement.setLong(5, pair.birthdayB)
                    else statement.setNull(5, java.sql.Types.BIGINT)
                    statement.setLong(6, pair.updatedAt)
                    statement.setObject(7, java.util.UUID.fromString(pairId))
                    statement.setLong(8, pair.updatedAt)
                    statement.executeUpdate()
                }
            }

            changes.events.forEach { event ->
                applied += tx.prepareStatement(
                    """
                    INSERT INTO events (id, pair_id, title, date_millis, annual, updated_at, deleted_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET title = EXCLUDED.title,
                        date_millis = EXCLUDED.date_millis, annual = EXCLUDED.annual,
                        updated_at = EXCLUDED.updated_at, deleted_at = EXCLUDED.deleted_at
                    WHERE events.pair_id = EXCLUDED.pair_id AND EXCLUDED.updated_at > events.updated_at
                    """.trimIndent()
                ).use { statement ->
                    statement.setObject(1, java.util.UUID.fromString(event.id))
                    statement.setObject(2, java.util.UUID.fromString(pairId))
                    statement.setString(3, event.title)
                    statement.setLong(4, event.dateMillis)
                    statement.setBoolean(5, event.annual)
                    statement.setLong(6, event.updatedAt)
                    if (event.deletedAt != null) statement.setLong(7, event.deletedAt)
                    else statement.setNull(7, java.sql.Types.BIGINT)
                    statement.executeUpdate()
                }
            }

            changes.wishes.forEach { wish ->
                applied += tx.prepareStatement(
                    """
                    INSERT INTO wishes (id, pair_id, title, note, price_estimate, status, updated_at,
                        deleted_at, priority, url, surprise, owner_device_id, experience, steps)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET title = EXCLUDED.title, note = EXCLUDED.note,
                        price_estimate = EXCLUDED.price_estimate, status = EXCLUDED.status,
                        updated_at = EXCLUDED.updated_at, deleted_at = EXCLUDED.deleted_at,
                        priority = EXCLUDED.priority, url = EXCLUDED.url,
                        surprise = EXCLUDED.surprise,
                        owner_device_id = CASE WHEN EXCLUDED.surprise OR wishes.owner_device_id = ''
                            THEN EXCLUDED.owner_device_id ELSE wishes.owner_device_id END,
                        was_public = wishes.was_public OR NOT wishes.surprise,
                        experience = COALESCE(EXCLUDED.experience, wishes.experience),
                        steps = COALESCE(EXCLUDED.steps, wishes.steps)
                    WHERE wishes.pair_id = EXCLUDED.pair_id AND (EXCLUDED.updated_at > wishes.updated_at OR
                        (EXCLUDED.updated_at = wishes.updated_at AND wishes.steps IS NULL AND wishes.experience IS NULL
                          AND EXCLUDED.steps IS NOT NULL AND EXCLUDED.experience IS NOT NULL
                          AND wishes.title = EXCLUDED.title AND wishes.note = EXCLUDED.note
                          AND wishes.status = EXCLUDED.status AND wishes.surprise = EXCLUDED.surprise
                          AND wishes.deleted_at IS NULL AND EXCLUDED.deleted_at IS NULL))
                      AND (NOT wishes.surprise OR wishes.owner_device_id = ?)
                    """.trimIndent()
                ).use { statement ->
                    statement.setObject(1, java.util.UUID.fromString(wish.id))
                    statement.setObject(2, java.util.UUID.fromString(pairId))
                    statement.setString(3, wish.title)
                    statement.setString(4, wish.note)
                    if (wish.priceEstimate != null) statement.setLong(5, wish.priceEstimate)
                    else statement.setNull(5, java.sql.Types.BIGINT)
                    statement.setString(6, wish.status)
                    statement.setLong(7, wish.updatedAt)
                    if (wish.deletedAt != null) statement.setLong(8, wish.deletedAt)
                    else statement.setNull(8, java.sql.Types.BIGINT)
                    statement.setInt(9, wish.priority)
                    statement.setString(10, wish.url)
                    statement.setBoolean(11, wish.surprise)
                    statement.setString(12, deviceId)
                    statement.setString(13, if (wish.deletedAt != null) "" else wish.experience)
                    statement.setString(14, if (wish.deletedAt != null) "[]" else wish.steps)
                    statement.setString(15, deviceId)
                    statement.executeUpdate()
                }
            }

            changes.gifts.forEach { gift ->
                applied += tx.prepareStatement(
                    """
                    INSERT INTO gifts (id, pair_id, title, note, budget, status, updated_at,
                        deleted_at, wish_id, surprise, owner_device_id, bought_at, given_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET title = EXCLUDED.title, note = EXCLUDED.note,
                        budget = EXCLUDED.budget, status = EXCLUDED.status,
                        updated_at = EXCLUDED.updated_at, deleted_at = EXCLUDED.deleted_at,
                        wish_id = EXCLUDED.wish_id, surprise = EXCLUDED.surprise,
                        owner_device_id = EXCLUDED.owner_device_id,
                        bought_at = EXCLUDED.bought_at, given_at = EXCLUDED.given_at
                    WHERE gifts.pair_id = EXCLUDED.pair_id AND EXCLUDED.updated_at > gifts.updated_at
                      AND (NOT gifts.surprise OR gifts.status = 'GIVEN' OR
                           gifts.owner_device_id = EXCLUDED.owner_device_id)
                    """.trimIndent()
                ).use { statement ->
                    statement.setObject(1, java.util.UUID.fromString(gift.id))
                    statement.setObject(2, java.util.UUID.fromString(pairId))
                    statement.setString(3, gift.title)
                    statement.setString(4, gift.note)
                    if (gift.budget != null) statement.setLong(5, gift.budget)
                    else statement.setNull(5, java.sql.Types.BIGINT)
                    statement.setString(6, gift.status)
                    statement.setLong(7, gift.updatedAt)
                    if (gift.deletedAt != null) statement.setLong(8, gift.deletedAt)
                    else statement.setNull(8, java.sql.Types.BIGINT)
                    if (gift.wishId != null) statement.setString(9, gift.wishId)
                    else statement.setNull(9, java.sql.Types.VARCHAR)
                    statement.setBoolean(10, gift.surprise)
                    statement.setString(11, if (gift.surprise) deviceId else "")
                    if (gift.boughtAt != null) statement.setLong(12, gift.boughtAt)
                    else statement.setNull(12, java.sql.Types.BIGINT)
                    if (gift.givenAt != null) statement.setLong(13, gift.givenAt)
                    else statement.setNull(13, java.sql.Types.BIGINT)
                    statement.executeUpdate()
                }
            }

            changes.pokes.forEach { poke ->
                applied += tx.prepareStatement(
                    """
                    INSERT INTO pokes (id, pair_id, text, created_at, updated_at, deleted_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET text = EXCLUDED.text,
                        created_at = EXCLUDED.created_at, updated_at = EXCLUDED.updated_at,
                        deleted_at = EXCLUDED.deleted_at
                    WHERE pokes.pair_id = EXCLUDED.pair_id AND EXCLUDED.updated_at > pokes.updated_at
                    """.trimIndent()
                ).use { statement ->
                    statement.setObject(1, java.util.UUID.fromString(poke.id))
                    statement.setObject(2, java.util.UUID.fromString(pairId))
                    statement.setString(3, poke.text)
                    statement.setLong(4, if (poke.createdAt > 0) poke.createdAt else poke.updatedAt)
                    statement.setLong(5, poke.updatedAt)
                    if (poke.deletedAt != null) statement.setLong(6, poke.deletedAt)
                    else statement.setNull(6, java.sql.Types.BIGINT)
                    statement.executeUpdate()
                }
            }

            changes.quizScores.forEach { score ->
                applied += tx.prepareStatement(
                    """
                    INSERT INTO quiz_scores (id, pair_id, quiz_id, percent, passed_at, updated_at, deleted_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET percent = EXCLUDED.percent,
                        passed_at = EXCLUDED.passed_at, updated_at = EXCLUDED.updated_at,
                        deleted_at = EXCLUDED.deleted_at
                    WHERE quiz_scores.pair_id = EXCLUDED.pair_id AND EXCLUDED.updated_at > quiz_scores.updated_at
                    """.trimIndent()
                ).use { statement ->
                    statement.setObject(1, java.util.UUID.fromString(score.id))
                    statement.setObject(2, java.util.UUID.fromString(pairId))
                    statement.setString(3, score.quizId)
                    statement.setInt(4, score.percent)
                    statement.setLong(5, if (score.passedAt > 0) score.passedAt else score.updatedAt)
                    statement.setLong(6, score.updatedAt)
                    if (score.deletedAt != null) statement.setLong(7, score.deletedAt)
                    else statement.setNull(7, java.sql.Types.BIGINT)
                    statement.executeUpdate()
                }
            }

            changes.lessons.forEach { lesson ->
                applied += tx.prepareStatement(
                    """
                    INSERT INTO lessons (id, pair_id, subject, weekday, start_minute, end_minute,
                        room, teacher, textbook_by, updated_at, deleted_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, COALESCE(?, ''), ?, ?)
                    ON CONFLICT (id) DO UPDATE SET subject = EXCLUDED.subject,
                        weekday = EXCLUDED.weekday, start_minute = EXCLUDED.start_minute,
                        end_minute = EXCLUDED.end_minute, room = EXCLUDED.room,
                        teacher = EXCLUDED.teacher,
                        textbook_by = COALESCE(?, lessons.textbook_by),
                        updated_at = EXCLUDED.updated_at,
                        deleted_at = EXCLUDED.deleted_at
                    WHERE lessons.pair_id = EXCLUDED.pair_id AND EXCLUDED.updated_at > lessons.updated_at
                    """.trimIndent()
                ).use { statement ->
                    statement.setObject(1, java.util.UUID.fromString(lesson.id))
                    statement.setObject(2, java.util.UUID.fromString(pairId))
                    statement.setString(3, lesson.subject)
                    statement.setInt(4, lesson.weekday)
                    statement.setInt(5, lesson.startMinute)
                    statement.setInt(6, lesson.endMinute)
                    statement.setString(7, lesson.room)
                    statement.setString(8, lesson.teacher)
                    statement.setString(9, lesson.textbookBy)
                    statement.setLong(10, lesson.updatedAt)
                    if (lesson.deletedAt != null) statement.setLong(11, lesson.deletedAt)
                    else statement.setNull(11, java.sql.Types.BIGINT)
                    statement.setString(12, lesson.textbookBy)
                    statement.executeUpdate()
                }
            }

            changes.tasks.forEach { task ->
                applied += tx.prepareStatement(
                    """
                    INSERT INTO tasks (id, pair_id, title, note, due_at, is_completed,
                        created_by, created_at, updated_at, deleted_at, version)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET title = EXCLUDED.title,
                        note = EXCLUDED.note, due_at = EXCLUDED.due_at,
                        is_completed = EXCLUDED.is_completed, created_by = EXCLUDED.created_by,
                        created_at = EXCLUDED.created_at, updated_at = EXCLUDED.updated_at,
                        deleted_at = EXCLUDED.deleted_at, version = EXCLUDED.version
                    WHERE tasks.pair_id = EXCLUDED.pair_id AND EXCLUDED.updated_at > tasks.updated_at
                    """.trimIndent()
                ).use { statement ->
                    statement.setObject(1, java.util.UUID.fromString(task.id))
                    statement.setObject(2, java.util.UUID.fromString(pairId))
                    statement.setString(3, task.title)
                    statement.setString(4, task.note)
                    if (task.dueAt != null) statement.setLong(5, task.dueAt)
                    else statement.setNull(5, java.sql.Types.BIGINT)
                    statement.setBoolean(6, task.isCompleted)
                    statement.setString(7, task.createdBy)
                    statement.setLong(8, if (task.createdAt > 0) task.createdAt else task.updatedAt)
                    statement.setLong(9, task.updatedAt)
                    if (task.deletedAt != null) statement.setLong(10, task.deletedAt)
                    else statement.setNull(10, java.sql.Types.BIGINT)
                    statement.setLong(11, task.version.coerceAtLeast(1))
                    statement.executeUpdate()
                }
            }

            changes.cycleDays.forEach { day ->
                applied += tx.prepareStatement(
                    """
                    INSERT INTO cycle_days (id, pair_id, date_millis, period, flow, symptoms, mood,
                        weight, note, updated_at, deleted_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET date_millis = EXCLUDED.date_millis,
                        period = EXCLUDED.period, flow = EXCLUDED.flow,
                        symptoms = EXCLUDED.symptoms, mood = EXCLUDED.mood,
                        weight = EXCLUDED.weight, note = EXCLUDED.note,
                        updated_at = EXCLUDED.updated_at, deleted_at = EXCLUDED.deleted_at
                    WHERE cycle_days.pair_id = EXCLUDED.pair_id AND EXCLUDED.updated_at > cycle_days.updated_at
                    """.trimIndent()
                ).use { statement ->
                    statement.setString(1, day.id)
                    statement.setObject(2, java.util.UUID.fromString(pairId))
                    statement.setLong(3, day.dateMillis)
                    statement.setBoolean(4, day.period)
                    statement.setString(5, day.flow)
                    statement.setArray(6, tx.createArrayOf("text", day.symptoms.toTypedArray()))
                    statement.setString(7, day.mood)
                    if (day.weight != null) statement.setFloat(8, day.weight)
                    else statement.setNull(8, java.sql.Types.REAL)
                    statement.setString(9, day.note)
                    statement.setLong(10, day.updatedAt)
                    if (day.deletedAt != null) statement.setLong(11, day.deletedAt)
                    else statement.setNull(11, java.sql.Types.BIGINT)
                    statement.executeUpdate()
                }
            }

            changes.cycleSettings.forEach { settings ->
                applied += tx.prepareStatement(
                    """
                    INSERT INTO cycle_settings (id, pair_id, cycle_length, period_length,
                        updated_at, deleted_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET cycle_length = EXCLUDED.cycle_length,
                        period_length = EXCLUDED.period_length,
                        updated_at = EXCLUDED.updated_at, deleted_at = EXCLUDED.deleted_at
                    WHERE cycle_settings.pair_id = EXCLUDED.pair_id AND EXCLUDED.updated_at > cycle_settings.updated_at
                    """.trimIndent()
                ).use { statement ->
                    statement.setString(1, settings.id)
                    statement.setObject(2, java.util.UUID.fromString(pairId))
                    statement.setInt(3, settings.cycleLength.coerceAtLeast(1))
                    statement.setInt(4, settings.periodLength.coerceAtLeast(1))
                    statement.setLong(5, settings.updatedAt)
                    if (settings.deletedAt != null) statement.setLong(6, settings.deletedAt)
                    else statement.setNull(6, java.sql.Types.BIGINT)
                    statement.executeUpdate()
                }
            }

            changes.diaryEntries.forEach { entry ->
                applied += tx.prepareStatement(
                    """
                    INSERT INTO diary_entries (id, pair_id, date_millis, mood, title, body,
                        updated_at, deleted_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET date_millis = EXCLUDED.date_millis,
                        mood = EXCLUDED.mood, title = EXCLUDED.title, body = EXCLUDED.body,
                        updated_at = EXCLUDED.updated_at, deleted_at = EXCLUDED.deleted_at
                    WHERE diary_entries.pair_id = EXCLUDED.pair_id
                      AND EXCLUDED.updated_at > diary_entries.updated_at
                    """.trimIndent()
                ).use { statement ->
                    statement.setObject(1, java.util.UUID.fromString(entry.id))
                    statement.setObject(2, java.util.UUID.fromString(pairId))
                    statement.setLong(3, entry.dateMillis)
                    statement.setString(4, entry.mood)
                    statement.setString(5, entry.title)
                    statement.setString(6, entry.body)
                    statement.setLong(7, entry.updatedAt)
                    if (entry.deletedAt != null) statement.setLong(8, entry.deletedAt)
                    else statement.setNull(8, java.sql.Types.BIGINT)
                    statement.executeUpdate()
                }
            }

            changes.diaryReminders.forEach { reminder ->
                applied += tx.prepareStatement(
                    """
                    INSERT INTO diary_reminders (id, pair_id, text, remind_at, done_at,
                        updated_at, deleted_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET text = EXCLUDED.text,
                        remind_at = EXCLUDED.remind_at, done_at = EXCLUDED.done_at,
                        updated_at = EXCLUDED.updated_at, deleted_at = EXCLUDED.deleted_at
                    WHERE diary_reminders.pair_id = EXCLUDED.pair_id
                      AND EXCLUDED.updated_at > diary_reminders.updated_at
                    """.trimIndent()
                ).use { statement ->
                    statement.setObject(1, java.util.UUID.fromString(reminder.id))
                    statement.setObject(2, java.util.UUID.fromString(pairId))
                    statement.setString(3, reminder.text)
                    statement.setLong(4, reminder.remindAt)
                    if (reminder.doneAt != null) statement.setLong(5, reminder.doneAt)
                    else statement.setNull(5, java.sql.Types.BIGINT)
                    statement.setLong(6, reminder.updatedAt)
                    if (reminder.deletedAt != null) statement.setLong(7, reminder.deletedAt)
                    else statement.setNull(7, java.sql.Types.BIGINT)
                    statement.executeUpdate()
                }
            }

            if (changes.pairEntries.isNotEmpty()) {
                applied += tx.pushEntries(pairId, deviceId, preferencesTokenHash, changes.pairEntries)
            }
            if (preferencesTokenHash != null && changes.partnerPreferences.isNotEmpty()) {
                val authorized = tx.prepareStatement(
                    """
                    SELECT 1 FROM devices d JOIN pairs p ON p.id = d.pair_id
                    WHERE d.pair_id = ? AND d.token_hash = ? AND d.preferences_owner_device_id = ?
                      AND lower(d.device_key) = lower(?) AND p.deleted_at IS NULL
                    """.trimIndent()
                ).use { statement ->
                    statement.setObject(1, java.util.UUID.fromString(pairId))
                    statement.setString(2, preferencesTokenHash)
                    statement.setObject(3, java.util.UUID.fromString(deviceId))
                    statement.setString(4, deviceId)
                    statement.executeQuery().use { it.next() }
                }
                if (authorized) changes.partnerPreferences.forEach { card ->
                    applied += pushPartnerPreferences(tx, card)
                }
            }

            applied
        }
    }

    private fun pushPartnerPreferences(connection: Connection, incoming: PartnerPreferencesDto): Int {
        // Удаление стирает и те поля, о которых клиент ещё не знает.
        val card = if (incoming.deletedAt == null) incoming else incoming.copy(
            sizes = "", shoeSize = "", treats = "", flowers = "", fragrances = "",
            dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = "", avoid = "", note = "", extra = emptyMap()
        )
        val id = java.util.UUID.fromString(card.id)
        val pair = java.util.UUID.fromString(card.pairId)
        val owner = java.util.UUID.fromString(card.ownerDeviceId)
        // Обновляем слот (pair, owner), сохраняя canonical id после повторного join.
        // Версия приоритетна: часы телефона могут отставать от серверного tombstone после leave.
        // Чужой id нельзя использовать даже как псевдоним собственной карточки.
        val updated = connection.prepareStatement(
            """
            UPDATE partner_preferences SET sizes = ?, treats = ?, flowers = ?, fragrances = ?, avoid = ?, note = ?,
                updated_at = ?, deleted_at = ?, version = GREATEST(version + 1, ?),
                shoe_size = COALESCE(?, shoe_size), disliked_treats = COALESCE(?, disliked_treats),
                disliked_flowers = COALESCE(?, disliked_flowers), disliked_fragrances = COALESCE(?, disliked_fragrances),
                extra = COALESCE(?, extra)
            WHERE pair_id = ? AND owner_device_id = ?
              AND (version < ? OR (version = ? AND updated_at < ?))
              AND NOT EXISTS (SELECT 1 FROM partner_preferences claimed_id
                              WHERE claimed_id.id = ?
                                AND (claimed_id.pair_id <> ? OR claimed_id.owner_device_id <> ?))
            """.trimIndent()
        ).use { statement ->
            statement.setString(1, card.sizes)
            statement.setString(2, card.treats)
            statement.setString(3, card.flowers)
            statement.setString(4, card.fragrances)
            statement.setString(5, card.avoid)
            statement.setString(6, card.note)
            statement.setLong(7, card.updatedAt)
            if (card.deletedAt != null) statement.setLong(8, card.deletedAt)
            else statement.setNull(8, java.sql.Types.BIGINT)
            statement.setLong(9, card.version)
            statement.setString(10, card.shoeSize)
            statement.setString(11, card.dislikedTreats)
            statement.setString(12, card.dislikedFlowers)
            statement.setString(13, card.dislikedFragrances)
            statement.setString(14, card.extra?.let { Json.encodeToString(it) })
            statement.setObject(15, pair)
            statement.setObject(16, owner)
            statement.setLong(17, card.version)
            statement.setLong(18, card.version)
            statement.setLong(19, card.updatedAt)
            statement.setObject(20, id)
            statement.setObject(21, pair)
            statement.setObject(22, owner)
            statement.executeUpdate()
        }
        if (updated > 0) return updated
        return connection.prepareStatement(
            """
            INSERT INTO partner_preferences (id, pair_id, owner_device_id, sizes, treats,
                flowers, fragrances, avoid, note, updated_at, deleted_at, version, shoe_size,
                disliked_treats, disliked_flowers, disliked_fragrances, extra)
            SELECT ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
            WHERE NOT EXISTS (SELECT 1 FROM partner_preferences WHERE pair_id = ? AND owner_device_id = ?)
            ON CONFLICT DO NOTHING
            """.trimIndent()
        ).use { statement ->
            statement.setObject(1, id)
            statement.setObject(2, pair)
            statement.setObject(3, owner)
            statement.setString(4, card.sizes)
            statement.setString(5, card.treats)
            statement.setString(6, card.flowers)
            statement.setString(7, card.fragrances)
            statement.setString(8, card.avoid)
            statement.setString(9, card.note)
            statement.setLong(10, card.updatedAt)
            if (card.deletedAt != null) statement.setLong(11, card.deletedAt)
            else statement.setNull(11, java.sql.Types.BIGINT)
            statement.setLong(12, card.version)
            statement.setString(13, card.shoeSize.orEmpty())
            statement.setString(14, card.dislikedTreats.orEmpty())
            statement.setString(15, card.dislikedFlowers.orEmpty())
            statement.setString(16, card.dislikedFragrances.orEmpty())
            statement.setString(17, Json.encodeToString(card.extra.orEmpty()))
            statement.setObject(18, pair)
            statement.setObject(19, owner)
            statement.executeUpdate()
        }
    }

    /** PostgreSQL `TEXT[]` → список строк. NULL и NULL-элементы пропускаются. */
    private fun java.sql.Array?.toStringList(): List<String> {
        val values = this?.array as? Array<*> ?: return emptyList()
        return values.mapNotNull { it as? String }
    }
}
