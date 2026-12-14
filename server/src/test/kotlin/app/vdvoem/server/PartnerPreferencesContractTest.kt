package app.vdvoem.server

import com.zaxxer.hikari.HikariDataSource
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.sql.SQLException
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assumptions.assumeTrue

/** Реальные PostgreSQL UUID, UNIQUE, revision-триггеры и Ktor-маршруты; та же opt-in БД, что ProtocolContractTest. */
class PartnerPreferencesContractTest {
    private data class Participant(val token: String, val key: String, val device: SyncDevice)

    @Test
    fun `round reveals both answers only after second submission across cursor and rejects retries`() = withDatabase { db ->
        val repo = Repository(db)
        val pair = repo.createPair(CreatePairRequest("A", "B", 0))
        val a = participant(repo, pair.second).device
        val b = participant(repo, repo.join(pair.third)!!.second).device
        fun SyncDevice.send(vararg entries: PublishedEntry) = repo.push(pairId, deviceId,
            ChangesDto(pairEntries = entries.toList()), preferencesTokenHash)
        fun SyncDevice.read(since: Long = 0) = repo.pull(pairId, since, deviceId, preferencesTokenHash).pairEntries
        val round = PublishedEntry(Db.newId(), "round", """{"question":12}""", a.deviceId, a.pairId, 1, 1)
        val answer = round.copy(id = Db.newId(), kind = "answer", parentId = round.id, payload = """{"answer":1,"guess":2}""")
        assertEquals(2, a.send(answer, round))
        assertEquals(listOf(round), b.read())
        assertEquals(0, a.send(answer.copy(id = Db.newId())))
        val cursor = repo.currentCursor(a.pairId)
        val reply = answer.copy(id = Db.newId(), ownerDeviceId = b.deviceId, payload = """{"answer":2,"guess":0}""")
        assertEquals(0, b.send(reply.copy(payload = """{"answer":2}""")))
        assertTrue(b.read(cursor).isEmpty())
        assertEquals(1, b.send(reply))
        assertEquals(setOf(answer, reply), b.read(cursor).toSet())
        assertEquals(setOf(answer, reply), a.read(cursor).toSet())
        assertEquals(0, b.send(reply.copy(version = 2, payload = answer.payload)))
        assertTrue(repo.pull(a.pairId, 0, a.deviceId).pairEntries.isEmpty())
    }

    private inner class QuizPair(db: HikariDataSource) {
        val repo = Repository(db)
        private val pair = repo.createPair(CreatePairRequest("A", "B", 0))
        val a = participant(repo, pair.second)
        val b = participant(repo, repo.join(pair.third)!!.second)

        fun Participant.start(quizId: String = "compatibility", attempt: Int = 1) = PublishedEntry(
            Db.newId(), "quizStart", """{"quizId":"$quizId","attempt":$attempt}""", device.deviceId, device.pairId, 1, 1
        )

        fun PublishedEntry.sheet(answers: String = "0,1,2,3,0,1,2") = copy(
            id = Db.newId(), kind = "quizSheet", parentId = id, payload = """{"answers":[$answers]}"""
        )

        fun Participant.send(entry: PublishedEntry) = repo.push(device.pairId, device.deviceId,
            ChangesDto(pairEntries = listOf(entry)), device.preferencesTokenHash)

        fun Participant.read(since: Long = 0) = repo.pull(device.pairId, since, device.deviceId,
            device.preferencesTokenHash).pairEntries

        fun Participant.sheets(since: Long = 0) = read(since).filter { it.kind == "quizSheet" }.toSet()
        fun cursor() = repo.currentCursor(a.device.pairId)
    }

    private fun withQuizPair(block: QuizPair.() -> Unit) = withDatabase { db -> QuizPair(db).block() }

    @Test
    fun `extra preferences survive legacy edits and accept only a full owner replacement`() = withQuizPair {
        val initial = card(a).copy(extra = mapOf("ringSize" to "17", "drinks" to "чай"))
        assertEquals(1, push(repo, a, initial))
        val rejected = assertFailsWith<IllegalArgumentException> {
            push(repo, b, initial.copy(version = 2, extra = emptyMap()))
        }
        assertEquals("preferences owner mismatch", rejected.message)
        assertEquals(initial, pull(repo, b).single())
        assertEquals(1, push(repo, a, initial.copy(version = 2, extra = null, sizes = "M")))
        assertEquals(initial.extra, pull(repo, b).single().extra)
        assertEquals(1, push(repo, a, initial.copy(version = 3, extra = emptyMap())))
        assertEquals(emptyMap(), pull(repo, b).single().extra)
        assertNotNull(validatePartnerPreferences(initial.pairId, initial.ownerDeviceId,
            listOf(initial.copy(extra = mapOf("drinks" to "a".repeat(4001))))))
    }

    @Test
    fun `requests and drawings stay in their pair and leave clears shared payloads`() = withQuizPair {
        val request = a.start().copy(kind = "need", payload = """{"choice":"STAY","note":""}""")
        val drawing = a.start().copy(kind = "drawing", payload = """{"v":1,"bg":0,"ink":"ABABAAAA"}""")
        assertEquals(0, a.send(drawing.copy(kind = "drawingDraft")))
        assertEquals(0, a.send(drawing.copy(payload = drawing.payload.replace("ABABAAAA", "ABACAAAA"))))
        assertEquals(0, a.send(drawing.copy(payload = drawing.payload + " ")))
        assertEquals(0, a.send(drawing.copy(payload = """{"bg":0,"v":1,"ink":"ABABAAAA"}""")))
        assertEquals(1, a.send(drawing))
        assertEquals(0, b.send(drawing.copy(version = 2)))
        assertEquals(1, a.send(request))
        val ack = b.start().copy(kind = "needAck", parentId = request.id, payload = """{"version":1}""")
        assertEquals(0, a.send(ack.copy(ownerDeviceId = a.device.deviceId)))
        assertEquals(1, b.send(ack))
        assertEquals(setOf(request, ack, drawing), a.read().toSet())
        val foreign = participant(repo, repo.createPair(CreatePairRequest("C", "D", 0)).second)
        assertTrue(foreign.read().isEmpty())
        assertEquals(0, foreign.send(ack.copy(ownerDeviceId = foreign.device.deviceId, pairId = foreign.device.pairId)))
        assertEquals(1, a.send(request.copy(payload = "", version = 2, updatedAt = 3, deletedAt = 3)))
        assertTrue(b.read().single { it.id == ack.id }.deletedAt != null)
        assertTrue(repo.revokeDevice(a.token))
        assertTrue(b.read().all { it.payload.isEmpty() && it.deletedAt != null })
    }

    @Test
    fun `two offline marks on one packing item and different bingo cells survive both pushes`() = withQuizPair {
        val item = a.start().copy(kind = "packing", payload = """{"title":"Тетрадь","assignment":"BOTH","date":"2026-12-15"}""")
        val board = b.start().copy(kind = "bingo", payload = """{"month":"2026-12","size":3,"tasks":["A","B","C","D","E","F","G","H","I"]}""")
        assertEquals(1, a.send(item))
        assertEquals(1, b.send(board))
        val since = cursor()
        listOf(a, b).forEachIndexed { index, user ->
            assertEquals(1, user.send(user.start().copy(kind = "packed", parentId = item.id, payload = """{"packed":true}""")))
            val cell = user.start().copy(kind = "bingoCell", parentId = board.id,
                payload = """{"index":$index,"text":"Task $index","done":true}""")
            assertEquals(0, user.send(cell.copy(payload = """{"index":9,"text":"outside","done":true}""")))
            assertEquals(1, user.send(cell))
            assertEquals(0, user.send(cell.copy(version = 2)))
        }
        assertEquals(a.read(since), b.read(since))
        assertEquals(4, a.read(since).size)
        assertEquals(1, b.send(item.copy(version = 2, payload = item.payload.replace("Тетрадь", "Книга"))))
        assertEquals(0, a.send(item.copy(version = 2)))
        assertTrue(a.read().single { it.id == item.id }.payload.contains("Книга"))
    }

    @Test
    fun `quiz reveals both sheets across the cursor only after two complete submissions`() = withQuizPair {
        val first = a.start()
        val second = b.start()
        assertEquals(1, a.send(first))
        assertEquals(1, b.send(second))
        val beforeSheet = cursor()
        val sheet = first.sheet()
        val reply = second.sheet("3,2,3,3,3,2,3")
        assertEquals(1, a.send(sheet))
        assertEquals(setOf(sheet), a.sheets())
        assertEquals(setOf(sheet), a.sheets(beforeSheet))
        assertTrue(b.sheets().isEmpty())
        assertTrue(b.sheets(beforeSheet).isEmpty())
        val beforeReveal = cursor()
        assertEquals(0, b.send(second.sheet("0,1,2,3,0,1")))
        assertTrue(b.sheets().isEmpty())
        assertEquals(1, b.send(reply))
        for (participant in listOf(a, b)) {
            assertEquals(setOf(sheet, reply), participant.sheets())
            assertEquals(setOf(sheet, reply), participant.sheets(beforeReveal))
        }
        assertEquals(0, a.send(first.sheet()))
        assertEquals(0, b.send(reply.copy(version = 2, updatedAt = 2, payload = sheet.payload)))
        assertEquals(setOf(sheet, reply), a.sheets())
    }

    @Test
    fun `quiz starts normalize keys and require sequential attempts without duplicates or edits`() = withQuizPair {
        val start = a.start()
        for (payload in listOf(
            """{"quizId":"compatibility","attempt":1,"extra":0}""",
            a.start("unknown").payload, a.start(attempt = 0).payload, a.start(attempt = 2).payload
        )) {
            assertEquals(0, a.send(start.copy(payload = payload)), payload)
        }
        assertEquals(1, a.send(start.copy(payload = """{"attempt":1, "quizId":"compatibility"}""")))
        assertEquals(0, a.send(a.start().copy(payload = """{"quizId":"compatibility", "attempt":1}""")))
        assertEquals(0, a.send(a.start()))
        assertEquals(0, a.send(start.copy(version = 2, updatedAt = 2, payload = a.start("love_language").payload)))
        assertEquals(0, b.send(b.start().copy(id = start.id)))
        assertEquals(1, b.send(b.start()))
        assertEquals(start, a.read().single { it.id == start.id })
    }

    @Test
    fun `quiz sheets require their own start and exactly seven choices within question bounds`() = withQuizPair {
        val first = a.start()
        val second = b.start()
        assertEquals(1, a.send(first))
        assertEquals(1, b.send(second))
        assertEquals(0, a.send(first.sheet().copy(parentId = second.id)))
        assertEquals(0, a.send(first.sheet().copy(parentId = Db.newId())))
        assertEquals(0, a.send(first.sheet().copy(id = first.id)))
        for (answers in listOf("", "0,1,2,3,0,1", "0,1,2,3,0,1,2,3", "-1,1,2,3,0,1,2")) {
            assertEquals(0, a.send(first.sheet(answers)), answers)
        }
        val counts = listOf(4, 3, 4, 4, 4, 3, 4)
        for (index in counts.indices) {
            val answers = counts.mapIndexed { i, count -> if (i == index) count else 0 }.joinToString(",")
            assertEquals(0, a.send(first.sheet(answers)), answers)
        }
        assertTrue(a.sheets().isEmpty())
        assertEquals(1, a.send(first.sheet("3,2,3,3,3,2,3")))
        assertEquals(0, a.send(first.sheet()))
        assertTrue(b.sheets().isEmpty())
    }

    @Test
    fun `different quizzes and later attempts reveal independently`() = withQuizPair {
        val first = a.start()
        val second = b.start()
        val sheet = first.sheet()
        val reply = second.sheet()
        assertEquals(1, a.send(first))
        assertEquals(1, b.send(second))
        assertEquals(1, a.send(sheet))
        val otherSheets = mutableSetOf<PublishedEntry>()
        for (quizId in listOf("love_language", "who_is_who", "home_money", "future_plans")) {
            val other = b.start(quizId)
            val otherSheet = other.sheet("3,3,3,3,3,3,3")
            assertEquals(1, b.send(other))
            assertEquals(0, b.send(other.sheet("3,3,3,3,3,3,4")))
            assertEquals(1, b.send(otherSheet))
            otherSheets.add(otherSheet)
            assertEquals(setOf(sheet), a.sheets())
            assertEquals(otherSheets.toSet(), b.sheets())
        }
        assertEquals(1, b.send(reply))
        assertEquals(setOf(sheet, reply), a.sheets())
        assertEquals(0, a.send(a.start(attempt = 3)))
        val nextA = a.start(attempt = 2)
        val nextB = b.start(attempt = 2)
        assertEquals(1, a.send(nextA))
        assertEquals(1, b.send(nextB))
        val nextSheet = nextA.sheet()
        val nextReply = nextB.sheet()
        assertEquals(1, b.send(nextReply))
        assertEquals(setOf(sheet, reply), a.sheets())
        val beforeReveal = cursor()
        assertEquals(1, a.send(nextSheet))
        assertEquals(setOf(nextSheet, nextReply), a.sheets(beforeReveal))
        assertEquals(setOf(nextSheet, nextReply), b.sheets(beforeReveal))
        assertEquals(setOf(sheet, reply, nextSheet, nextReply), a.sheets())
    }

    @Test
    fun `leave revokes previously revealed quiz data and never reveals a pending sheet`() = withQuizPair {
        val first = a.start()
        val second = b.start()
        val shared = first.sheet()
        assertEquals(1, a.send(first))
        assertEquals(1, b.send(second))
        assertEquals(1, a.send(shared))
        assertEquals(1, b.send(second.sheet()))
        assertTrue(shared in b.sheets())
        val pending = a.start(attempt = 2)
        val hidden = pending.sheet()
        assertEquals(1, a.send(pending))
        assertEquals(1, a.send(hidden))
        assertTrue(hidden !in b.sheets())
        val beforeLeave = cursor()
        assertTrue(repo.revokeDevice(a.token))
        val changes = b.read(beforeLeave)
        val revoked = changes.single { it.id == shared.id }
        assertNotNull(revoked.deletedAt)
        assertTrue(revoked.payload.isEmpty())
        for (entry in (changes + b.read()).filter { it.ownerDeviceId == a.device.deviceId }) {
            assertNotNull(entry.deletedAt)
            assertTrue(entry.payload.isEmpty())
        }
    }

    @Test
    fun `private owners can revoke and share again and child records follow parent deletion`() = withDatabase { db ->
        val repo = Repository(db)
        val pair = repo.createPair(CreatePairRequest("A", "B", 0))
        val a = participant(repo, pair.second).device
        val b = participant(repo, repo.join(pair.third)!!.second).device
        fun SyncDevice.send(entry: PublishedEntry) = repo.push(pairId, deviceId,
            ChangesDto(pairEntries = listOf(entry)), preferencesTokenHash)
        fun SyncDevice.read() = repo.pull(pairId, 0, deviceId, preferencesTokenHash).pairEntries
        for (kind in listOf("support", "mood", "homework", "plan", "date")) {
            val text = if (kind == "homework") "a".repeat(1_200_000) else "текст"
            val row = PublishedEntry(Db.newId(), kind, """{"data":"$text"}""", a.deviceId, a.pairId, 1, 1)
            assertEquals(1, a.send(row))
            assertEquals(row, b.read().single { it.id == row.id })
            assertEquals(0, b.send(row.copy(ownerDeviceId = b.deviceId, version = 2)))
            val editable = kind in setOf("plan", "date")
            assertEquals(if (editable) 1 else 0, b.send(row.copy(version = 2)))
            if (kind == "homework" || kind == "plan") {
                val child = row.copy(id = Db.newId(), ownerDeviceId = b.deviceId, parentId = row.id,
                    kind = if (kind == "plan") "topic" else "homeworkStatus", payload = "{}")
                assertEquals(1, b.send(child))
                assertTrue(child in a.read())
            }
            assertEquals(1, a.send(row.copy(version = 3, updatedAt = 3, deletedAt = 3, payload = "")))
            assertTrue(b.read().filter { it.id == row.id || it.parentId == row.id }.all { it.deletedAt != null && it.payload.isEmpty() })
            if (!editable) assertEquals(1, a.send(row.copy(version = 4, updatedAt = 4)))
        }
        assertTrue(repo.revokeDevice(pair.second))
        assertTrue(b.read().all { it.payload.isEmpty() })
    }

    @Test
    fun `surprises hide wish extensions and old clients preserve both fields`() = withDatabase { db ->
        val repo = Repository(db)
        val pair = repo.createPair(CreatePairRequest("A", "B", 0))
        val a = participant(repo, pair.second).device
        val b = participant(repo, repo.join(pair.third)!!.second).device
        fun SyncDevice.save(wish: WishDto) = repo.push(pairId, deviceId, ChangesDto(wishes = listOf(wish)), preferencesTokenHash)
        fun SyncDevice.wishes() = repo.pull(pairId, 0, deviceId, preferencesTokenHash).wishes
        val wish = WishDto(Db.newId(), "concert", status = "WANTED", updatedAt = 10, surprise = true,
            experience = """{"place":"park"}""", steps = """[{"title":"tickets"}]""")
        assertEquals(1, a.save(wish))
        assertTrue(b.wishes().isEmpty())
        assertEquals(0, b.save(wish.copy(updatedAt = 11, surprise = false)))
        assertEquals(1, a.save(wish.copy(updatedAt = 12, surprise = false)))
        assertEquals(1, b.save(wish.copy(updatedAt = 13, surprise = false, experience = null, steps = null)))
        assertEquals(wish.steps, a.wishes().single().steps)
        assertEquals(wish.experience, b.wishes().single().experience)
        assertEquals(1, a.save(wish.copy(updatedAt = 14)))
        assertEquals(WishDto(wish.id, "", status = "WANTED", updatedAt = 14, deletedAt = 14), b.wishes().single())
    }

    @Test
    fun `schema upgrades existing sizes and preferences in place and preserves data on restart`() = withDatabase { dataSource ->
        val schema = Db::class.java.getResourceAsStream("/schema.sql")!!.bufferedReader().use { it.readText() }
        val sandbox = "preferences_" + UUID.randomUUID().toString().replace("-", "")
        val pair = UUID.randomUUID()
        val id = UUID.randomUUID()
        val legacySizes = "  одежда M / EU 40\nобувь 38,5 (по бренду)  "
        val dislikes = mapOf("disliked_treats" to "мёд", "disliked_flowers" to "лилии", "disliked_fragrances" to "мускус")
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            try {
                connection.createStatement().use { sql ->
                    // Воспроизводим прежнюю таблицу только в отдельной схеме до отката транзакции.
                    sql.execute("CREATE SCHEMA $sandbox")
                    sql.execute("SET LOCAL search_path TO $sandbox")
                    sql.execute(schema)
                    sql.execute("""
                        ALTER TABLE $sandbox.partner_preferences DROP COLUMN shoe_size, DROP COLUMN disliked_treats,
                            DROP COLUMN disliked_flowers, DROP COLUMN disliked_fragrances, DROP COLUMN extra
                    """.trimIndent())
                    sql.executeUpdate("""
                        INSERT INTO pairs (id, name_a, name_b, since_millis, invite_code, updated_at, sync_cursor, revision)
                        VALUES ('$pair', 'A', 'B', 0, 'TEST', 1000, 17, 1)
                    """.trimIndent())
                    connection.prepareStatement("""
                        INSERT INTO partner_preferences (id, pair_id, owner_device_id, sizes, treats, flowers,
                            fragrances, avoid, note, updated_at, version)
                        VALUES (?, ?, ?, ?, 'чай', 'ирисы', 'цитрус', 'орехи', 'заметка', 1000, 8)
                    """.trimIndent()).use { insert ->
                        insert.setObject(1, id)
                        insert.setObject(2, pair)
                        insert.setObject(3, UUID.randomUUID())
                        insert.setString(4, legacySizes)
                        assertEquals(1, insert.executeUpdate())
                    }

                    fun checkRow(expectedShoes: String, expectedDislikes: Map<String, String> = emptyMap()) {
                        sql.executeQuery("SELECT * FROM partner_preferences").use { rows ->
                            assertTrue(rows.next())
                            assertEquals(id, rows.getObject("id", UUID::class.java))
                            assertEquals(legacySizes, rows.getString("sizes"))
                            assertEquals(expectedShoes, rows.getString("shoe_size"))
                            assertEquals("{}", rows.getString("extra"))
                            assertEquals("чай", rows.getString("treats"))
                            assertEquals("ирисы", rows.getString("flowers"))
                            assertEquals("цитрус", rows.getString("fragrances"))
                            assertEquals("орехи", rows.getString("avoid"))
                            for (column in dislikes.keys) {
                                assertEquals(expectedDislikes[column].orEmpty(), rows.getString(column), column)
                            }
                            assertEquals("заметка", rows.getString("note"))
                            assertEquals(1_000L, rows.getLong("updated_at"))
                            assertEquals(8L, rows.getLong("version"))
                            assertEquals(17L, rows.getLong("revision"))
                            assertTrue(!rows.next())
                        }
                    }

                    sql.execute(schema)
                    checkRow("")
                    // Версия непосредственно перед «Не нравится» уже хранит обувь и общий avoid.
                    sql.executeUpdate("UPDATE partner_preferences SET shoe_size = 'EU 38,5'")
                    sql.execute("""
                        ALTER TABLE $sandbox.partner_preferences DROP COLUMN disliked_treats,
                            DROP COLUMN disliked_flowers, DROP COLUMN disliked_fragrances
                    """.trimIndent())
                    sql.execute(schema)
                    checkRow("EU 38,5")
                    sql.executeUpdate("""
                        UPDATE partner_preferences SET disliked_treats = 'мёд', disliked_flowers = 'лилии',
                            disliked_fragrances = 'мускус'
                    """.trimIndent())
                    sql.execute(schema)
                    checkRow("EU 38,5", dislikes)
                    for (column in dislikes.keys + "shoe_size") {
                        assertEquals(1, sql.executeUpdate("UPDATE partner_preferences SET $column = repeat('я', 4000)"))
                        val savepoint = connection.setSavepoint()
                        val error = assertFailsWith<SQLException> {
                            sql.executeUpdate("UPDATE partner_preferences SET $column = repeat('я', 4001)")
                        }
                        connection.rollback(savepoint)
                        assertEquals("23514", error.sqlState, "PostgreSQL CHECK for $column")
                    }
                    sql.execute(schema)
                    checkRow("я".repeat(4_000), dislikes.mapValues { "я".repeat(4_000) })
                }
            } finally {
                connection.rollback()
            }
        }
    }

    @Test
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    fun `Ktor ack and partner pull preserve omitted fields and clear and rewrite each dislike independently`() = withDatabase { dataSource ->
        val repository = Repository(dataSource)
        val pair = repository.createPair(CreatePairRequest("A", "B", 0L))
        val owner = participant(repository, pair.second)
        val partner = participant(repository, assertNotNull(repository.join(pair.third)).second)
        val json = Json {
            encodeDefaults = true
            explicitNulls = false
        }
        testApplication {
            application { configureServer(repository, MediaRepository(dataSource)) }
            suspend fun postCard(sent: PartnerPreferencesDto, since: Long) = client.post("/v1/sync") {
                val request = PushRequest(baseTime = since, changes = ChangesDto(partnerPreferences = listOf(sent)))
                header(HttpHeaders.Authorization, "Bearer ${owner.token}")
                header("X-Device-Id", owner.device.deviceId)
                header("X-Preference-Key", owner.key)
                header(HttpHeaders.ContentType, ContentType.Application.Json)
                setBody(json.encodeToString(PushRequest.serializer(), request))
            }

            suspend fun sync(version: Long, sent: PartnerPreferencesDto, expected: PartnerPreferencesDto = sent) {
                val since = repository.currentCursor(pair.first)
                val ack = postCard(sent.copy(version = version), since)
                val pulled = client.get("/v1/sync?since=$since") {
                    header(HttpHeaders.Authorization, "Bearer ${partner.token}")
                    header("X-Device-Id", partner.device.deviceId)
                    header("X-Preference-Key", partner.key)
                }
                for (response in listOf(ack, pulled)) {
                    assertEquals(HttpStatusCode.OK, response.status)
                    val changes = json.decodeFromString<SyncResponse>(response.bodyAsText()).changes
                    assertEquals(expected.copy(version = version), changes.partnerPreferences.single())
                }
            }

            val empty = card(owner)
            val patch = PartnerPreferencesDto(empty.id, empty.pairId, empty.ownerDeviceId, updatedAt = empty.updatedAt)
            val legacy = patch.copy(sizes = "M / обувь 38")
            sync(1, legacy, empty.copy(sizes = legacy.sizes))
            val full = empty.withAllFields()
            sync(2, full)
            val v15 = full.copy(shoeSize = null, dislikedTreats = null, dislikedFlowers = null, dislikedFragrances = null)
            sync(3, v15.copy(sizes = "S"), full.copy(sizes = "S"))
            sync(4, v15.copy(sizes = ""), full.copy(sizes = ""))
            val changed = full.copy(sizes = "L")
            sync(5, v15.copy(sizes = "L"), changed)
            sync(6, changed.copy(shoeSize = ""))
            val edited = changed.copy(shoeSize = "39", treats = "какао", note = "старый клиент")
            val v16 = edited.copy(dislikedTreats = null, dislikedFlowers = null, dislikedFragrances = null)
            sync(7, v16, edited)

            sync(8, v16.copy(dislikedTreats = ""), edited.copy(dislikedTreats = ""))
            val treats = edited.copy(dislikedTreats = "изюм")
            sync(9, v16.copy(dislikedTreats = "изюм"), treats)
            sync(10, v16.copy(dislikedFlowers = ""), treats.copy(dislikedFlowers = ""))
            val flowers = treats.copy(dislikedFlowers = "гвоздики")
            sync(11, v16.copy(dislikedFlowers = "гвоздики"), flowers)
            sync(12, v16.copy(dislikedFragrances = ""), flowers.copy(dislikedFragrances = ""))
            val fragrances = flowers.copy(dislikedFragrances = "лаванда")
            sync(13, v16.copy(dislikedFragrances = "лаванда"), fragrances)
            sync(14, v16, fragrances)

            val since = repository.currentCursor(pair.first)
            val long = "я".repeat(4_001)
            for (invalid in listOf(
                patch.copy(dislikedTreats = long), patch.copy(dislikedFlowers = long), patch.copy(dislikedFragrances = long)
            )) {
                assertEquals(HttpStatusCode.BadRequest, postCard(invalid.copy(version = 15), since).status)
            }
            assertEquals(fragrances.copy(version = 14), pull(repository, partner).single())
            sync(15, legacy.copy(deletedAt = legacy.updatedAt), empty.copy(deletedAt = legacy.updatedAt))
            sync(16, patch.copy(dislikedFlowers = "розы"), empty.copy(dislikedFlowers = "розы"))
        }
    }

    @Test
    fun `owner writes full row clears every field and stale versions cannot resurrect tombstone`() = withDatabase { dataSource ->
        val repository = Repository(dataSource)
        val pair = repository.createPair(CreatePairRequest("A", "B", 0L))
        val owner = participant(repository, pair.second)
        val partner = participant(repository, assertNotNull(repository.join(pair.third)).second)
        val empty = card(owner)
        val original = empty.withAllFields()
        val before = repository.currentCursor(pair.first)
        assertEquals(1, push(repository, owner, original))
        val createdCursor = repository.currentCursor(pair.first)
        assertTrue(createdCursor > before)
        assertEquals(original, pull(repository, partner, before).single())

        assertEquals(0, push(repository, owner, original), "network replay must be idempotent")
        val clear = empty.copy(updatedAt = 1_001L, version = 2)
        assertEquals(1, push(repository, owner, clear))
        assertEquals(clear, pull(repository, partner, createdCursor).single())
        assertEquals(0, push(repository, owner, original.copy(updatedAt = 1_002L)), "fresh clock cannot revive an old version")

        val deleted = clear.copy(updatedAt = 1_003L, deletedAt = 1_003L, version = 3)
        assertEquals(1, push(repository, owner, deleted.withAllFields()))
        assertEquals(0, push(repository, owner, clear.copy(updatedAt = 1_004L)), "stale offline version must not revive tombstone")
        assertEquals(deleted, pull(repository, partner).single())

        // Слот один на (pair, owner), повторный join с новым локальным id получает canonical id.
        val replacement = deleted.copy(id = UUID.randomUUID().toString(), note = "новое", updatedAt = 1_005L, deletedAt = null, version = 4)
        assertEquals(1, push(repository, owner, replacement))
        assertEquals(replacement.copy(id = original.id), pull(repository, partner).single())
    }

    @Test
    fun `partner is read only and pair and owner cannot be changed by reusing an existing id`() = withDatabase { dataSource ->
        val repository = Repository(dataSource)
        val first = repository.createPair(CreatePairRequest("A", "B", 0L))
        val owner = participant(repository, first.second)
        val partner = participant(repository, assertNotNull(repository.join(first.third)).second)
        val second = repository.createPair(CreatePairRequest("C", "D", 0L))
        val stranger = participant(repository, second.second)
        val original = card(owner).copy(note = "только владелец")
        assertEquals(1, push(repository, owner, original))

        // Даже с собственными корректными owner/pair нельзя захватить чужой id.
        assertEquals(0, push(repository, partner, card(partner).copy(id = original.id, note = "подмена", updatedAt = 2_000L)))
        assertEquals(0, push(repository, partner, card(partner).copy(id = original.id, updatedAt = 2_001L, deletedAt = 2_001L)))
        assertEquals(0, push(repository, stranger, card(stranger).copy(id = original.id, updatedAt = 2_002L)))
        assertTrue(pull(repository, stranger).isEmpty())
        assertEquals(original, pull(repository, owner).single())

        assertTrue(repository.pull(first.first, 0L, owner.device.deviceId).partnerPreferences.isEmpty(), "no proof means no preferences")
        assertTrue(repository.pull(first.first, 0L, owner.device.deviceId, stranger.device.preferencesTokenHash).partnerPreferences.isEmpty())
        assertEquals(0, repository.push(first.first, owner.device.deviceId, ChangesDto(partnerPreferences = listOf(original.copy(updatedAt = 3_000L))), stranger.device.preferencesTokenHash))
        assertEquals(original, pull(repository, owner).single())
    }

    @Test
    fun `owner reservation survives leave blocks collision and permits proven rejoin canonical card`() = withDatabase { dataSource ->
        val repository = Repository(dataSource)
        val pair = repository.createPair(CreatePairRequest("A", "B", 0L))
        val owner = participant(repository, pair.second)
        val partner = participant(repository, assertNotNull(repository.join(pair.third)).second)
        val empty = card(owner)
        val own = empty.withAllFields()
        val partnerCard = card(partner).copy(shoeSize = "43", dislikedTreats = "ирис", note = "своё остаётся")
        assertEquals(1, push(repository, owner, own))
        assertEquals(1, push(repository, partner, partnerCard))

        val collisionToken = assertNotNull(repository.join(pair.third)).second
        assertNull(repository.authenticateSyncDevice(collisionToken, owner.device.deviceId, key()))
        // Старый клиент получает общие записи без права на закреплённую чужую идентичность.
        val legacy = assertNotNull(repository.authenticateSyncDevice(collisionToken, owner.device.deviceId))
        assertEquals("", legacy.deviceId)
        assertTrue(repository.pull(pair.first, 0L, owner.device.deviceId).partnerPreferences.isEmpty())
        assertTrue(repository.revokeDevice(collisionToken), "legacy impersonation cannot erase another owner on leave")
        assertEquals(own, pull(repository, partner).single { it.id == own.id })

        val beforeLeave = repository.currentCursor(pair.first)
        val revoked = assertNotNull(repository.revokeDeviceWithPreferences(owner.token))
        assertTrue(revoked.cursor > beforeLeave)
        assertNull(repository.authenticateSyncDevice(owner.token, owner.device.deviceId, owner.key))
        val leaveChange = pull(repository, partner, beforeLeave).single()
        val deletedAt = assertNotNull(leaveChange.deletedAt)
        assertEquals(empty.copy(updatedAt = deletedAt, deletedAt = deletedAt, version = own.version + 1), leaveChange)
        assertEquals(partnerCard, pull(repository, partner).single { it.id == partnerCard.id })

        val retryToken = assertNotNull(repository.join(pair.third)).second
        assertNull(repository.authenticateSyncDevice(retryToken, owner.device.deviceId, key()), "revocation must never release owner reservation")
        val rebound = assertNotNull(repository.authenticateSyncDevice(retryToken, owner.device.deviceId, owner.key))
        val rejoined = Participant(retryToken, owner.key, rebound)
        val republished = own.copy(id = UUID.randomUUID().toString(), updatedAt = leaveChange.updatedAt + 1, version = leaveChange.version + 1)
        assertEquals(1, push(repository, rejoined, republished))
        assertEquals(republished.copy(id = own.id), pull(repository, partner).single { it.ownerDeviceId == own.ownerDeviceId })
        assertEquals(0, push(repository, rejoined, own.copy(updatedAt = republished.updatedAt + 1)), "pre-leave version cannot overwrite canonical card")

        // Та же установка в другой паре не читает прежнего партнёра и не переносит его id.
        val nextPair = repository.createPair(CreatePairRequest("A", "C", 0L))
        val switched = participant(repository, nextPair.second, owner.device.deviceId, owner.key)
        assertTrue(pull(repository, switched).isEmpty())
        assertEquals(0, push(repository, switched, card(switched).copy(id = own.id)))
        assertEquals(1, push(repository, switched, card(switched)))
        assertEquals(1, pull(repository, switched).size)
    }

    @Test
    fun `rejoin higher version wins despite slower phone clock and stale newer clocks cannot overwrite`() = withDatabase { dataSource ->
        val repository = Repository(dataSource)
        val pair = repository.createPair(CreatePairRequest("A", "B", 0L))
        val owner = participant(repository, pair.second)
        val partner = participant(repository, assertNotNull(repository.join(pair.third)).second)
        val original = card(owner).copy(note = "до выхода", version = 8)
        assertEquals(1, push(repository, owner, original))
        assertNotNull(repository.revokeDeviceWithPreferences(owner.token))
        val tombstone = pull(repository, partner).single()
        assertNotNull(tombstone.deletedAt)

        val rejoined = participant(
            repository, assertNotNull(repository.join(pair.third)).second, owner.device.deviceId, owner.key
        )
        val restored = original.copy(
            id = UUID.randomUUID().toString(), note = "сохранено на телефоне",
            updatedAt = original.updatedAt + 1, version = tombstone.version + 1
        )
        assertTrue(restored.updatedAt < tombstone.updatedAt, "phone clock trails the server leave timestamp")
        assertEquals(1, push(repository, rejoined, restored), "higher version must beat a newer tombstone clock")
        val canonical = restored.copy(id = original.id)
        assertEquals(canonical, pull(repository, partner).single())
        val acceptedCursor = repository.currentCursor(pair.first)

        assertEquals(0, push(repository, rejoined, restored), "retry with noncanonical id must not bump version")
        assertEquals(0, push(repository, rejoined, restored.copy(
            note = "старая копия с будущими часами", updatedAt = tombstone.updatedAt + 1, version = tombstone.version
        )), "older version cannot win by timestamp")
        assertTrue(pull(repository, partner, acceptedCursor).isEmpty(), "rejected writes must not revise the row")
        assertEquals(canonical, pull(repository, partner).single())

        // Равная версия с более новым timestamp повышается максимум на один.
        // Следующая локальная правка, сделанная во время этого push, остаётся принимаемой.
        val equalVersionWrite = canonical.copy(note = "отправлено", updatedAt = canonical.updatedAt + 1)
        val inFlightEdit = canonical.copy(note = "правка во время push", updatedAt = canonical.updatedAt + 2, version = canonical.version + 1)
        assertEquals(1, push(repository, rejoined, equalVersionWrite))
        assertEquals(equalVersionWrite.copy(version = canonical.version + 1), pull(repository, partner).single())
        assertEquals(0, push(repository, rejoined, equalVersionWrite), "same snapshot retry must remain idempotent")
        assertEquals(1, push(repository, rejoined, inFlightEdit), "in-flight edit shares bumped version but has newer timestamp")
        val finalCard = inFlightEdit.copy(version = inFlightEdit.version + 1)
        assertEquals(finalCard, pull(repository, partner).single())
        assertEquals(0, push(repository, rejoined, inFlightEdit))
        assertEquals(finalCard, pull(repository, partner).single())
    }

    @Test
    fun `Ktor rejects forged owners and proof collision and revoked tokens return 401`() = withDatabase { dataSource ->
        val repository = Repository(dataSource)
        val pair = repository.createPair(CreatePairRequest("A", "B", 0L))
        val owner = participant(repository, pair.second)
        val partner = participant(repository, assertNotNull(repository.join(pair.third)).second)
        val original = card(owner).copy(note = "владелец")
        val collisionToken = assertNotNull(repository.join(pair.third)).second
        testApplication {
            application { configureServer(repository, MediaRepository(dataSource)) }
            fun body(card: PartnerPreferencesDto) = Json.encodeToString(
                PushRequest.serializer(), PushRequest(changes = ChangesDto(partnerPreferences = listOf(card)))
            )

            val accepted = client.post("/v1/sync") {
                header(HttpHeaders.Authorization, "Bearer ${owner.token}")
                header("X-Device-Id", owner.device.deviceId)
                header("X-Preference-Key", owner.key)
                header(HttpHeaders.ContentType, ContentType.Application.Json)
                setBody(body(original))
            }
            assertEquals(HttpStatusCode.OK, accepted.status)
            val forged = client.post("/v1/sync") {
                header(HttpHeaders.Authorization, "Bearer ${partner.token}")
                header("X-Device-Id", partner.device.deviceId)
                header("X-Preference-Key", partner.key)
                header(HttpHeaders.ContentType, ContentType.Application.Json)
                setBody(body(original.copy(updatedAt = 2_000L)))
            }
            assertEquals(HttpStatusCode.BadRequest, forged.status)
            val collision = client.get("/v1/sync") {
                header(HttpHeaders.Authorization, "Bearer $collisionToken")
                header("X-Device-Id", owner.device.deviceId)
                header("X-Preference-Key", key())
            }
            assertEquals(HttpStatusCode.Unauthorized, collision.status)
            val unproven = client.post("/v1/sync") {
                header(HttpHeaders.Authorization, "Bearer ${owner.token}")
                header("X-Device-Id", owner.device.deviceId)
                header(HttpHeaders.ContentType, ContentType.Application.Json)
                setBody(body(original.copy(updatedAt = 2_001L)))
            }
            assertEquals(HttpStatusCode.Forbidden, unproven.status)
            val legacy = client.get("/v1/sync") { header(HttpHeaders.Authorization, "Bearer ${partner.token}") }
            assertEquals(HttpStatusCode.OK, legacy.status)
            assertTrue(Json { ignoreUnknownKeys = true }.decodeFromString<ChangesDto>(legacy.bodyAsText()).partnerPreferences.isEmpty())

            val pushConnection = PushHub.register(pair.first, Db.hash(partner.token))
            try {
                val left = client.post("/v1/pairs/leave") {
                    header(HttpHeaders.Authorization, "Bearer ${owner.token}")
                    header("X-Device-Id", owner.device.deviceId)
                    header("X-Preference-Key", owner.key)
                }
                assertEquals(HttpStatusCode.NoContent, left.status)
                assertTrue(pushConnection.outgoing.tryReceive().isSuccess, "remaining participant must receive revision notification")
                val revokedPull = client.get("/v1/sync") {
                    header(HttpHeaders.Authorization, "Bearer ${owner.token}")
                    header("X-Device-Id", owner.device.deviceId)
                    header("X-Preference-Key", owner.key)
                }
                assertEquals(HttpStatusCode.Unauthorized, revokedPull.status)
                val revokedPush = client.post("/v1/sync") {
                    header(HttpHeaders.Authorization, "Bearer ${owner.token}")
                    header("X-Device-Id", owner.device.deviceId)
                    header("X-Preference-Key", owner.key)
                    setBody(body(original))
                }
                assertEquals(HttpStatusCode.Unauthorized, revokedPush.status)
            } finally {
                PushHub.unregister(pushConnection)
            }
        }
    }

    private fun key() = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "")

    private fun participant(repository: Repository, token: String, deviceId: String = UUID.randomUUID().toString(), key: String = key()): Participant =
        Participant(token, key, assertNotNull(repository.authenticateSyncDevice(token, deviceId, key)))

    private fun card(participant: Participant) = PartnerPreferencesDto(
        id = UUID.randomUUID().toString(), pairId = participant.device.pairId,
        ownerDeviceId = participant.device.deviceId, updatedAt = 1_000L,
        sizes = "", shoeSize = "", treats = "", flowers = "", fragrances = "", avoid = "", note = "",
        dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = "", extra = emptyMap()
    )

    private fun PartnerPreferencesDto.withAllFields() = copy(
        sizes = "M", shoeSize = "38", treats = "чай", flowers = "ирисы", fragrances = "цитрус",
        dislikedTreats = "мёд", dislikedFlowers = "лилии", dislikedFragrances = "мускус", avoid = "орехи", note = "заметка"
    )

    private fun push(repository: Repository, participant: Participant, card: PartnerPreferencesDto): Int = repository.push(
        participant.device.pairId, participant.device.deviceId,
        ChangesDto(partnerPreferences = listOf(card)), participant.device.preferencesTokenHash
    )

    private fun pull(repository: Repository, participant: Participant, since: Long = 0L): List<PartnerPreferencesDto> = repository.pull(
        participant.device.pairId, since, participant.device.deviceId, participant.device.preferencesTokenHash
    ).partnerPreferences

    private fun <T> withDatabase(block: (HikariDataSource) -> T): T {
        assumeTrue(System.getenv("VDVOEM_TEST_DATABASE") == "1", "requires an explicitly provisioned disposable PostgreSQL")
        assumeTrue(!System.getenv("JDBC_URL").isNullOrBlank(), "JDBC_URL must point to disposable PostgreSQL")
        return (Db.connect() as HikariDataSource).use(block)
    }
}
