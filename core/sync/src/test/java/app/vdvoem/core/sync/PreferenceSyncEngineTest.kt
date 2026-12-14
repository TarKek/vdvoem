package app.vdvoem.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.repository.CycleRepository
import app.vdvoem.core.domain.repository.DiaryReminderRepository
import app.vdvoem.core.domain.repository.DiaryRepository
import app.vdvoem.core.domain.repository.GiftRepository
import app.vdvoem.core.domain.repository.LessonRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.repository.PartnerPreferencesRepository
import app.vdvoem.core.domain.repository.PokeRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.repository.PreferenceCards
import app.vdvoem.core.domain.repository.QuizScoreRepository
import app.vdvoem.core.domain.repository.TaskRepository
import app.vdvoem.core.domain.repository.WishRepository
import java.io.IOException
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class PreferenceSyncEngineTest {
    @Test
    fun `old server returning 200 without preferences leaves the card pending and retries it`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.replace(preferenceCard())
            fixture.pushReply = { 200 to """{"serverTime":11,"applied":1,"conflicts":[]}""" }
            assertEquals(1, fixture.pending.count())

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            assertEquals(11L, fixture.settings.current().lastServerTime)
            assertTrue(fixture.settings.acknowledgements(PREFERENCE_PAIR).isEmpty())
            assertEquals(1, fixture.pending.count())
            assertIs<SyncResult.Success>(fixture.engine.syncOnce())
            assertEquals(2, fixture.pushes.size)
            assertEquals(listOf(PREFERENCE_CARD), fixture.pushes[0].changes.partnerPreferences.map { it.id })
            assertEquals(fixture.pushes[0].changes, fixture.pushes[1].changes)
            assertEquals(1, fixture.pending.count())
        }
    }

    @Test
    fun `v15 v16 and partial canonical replies keep missing fields pending even after a clear`() = runBlocking {
        for (fields in listOf(preferenceCard().fields, PreferenceFields())) {
            val attached = preferenceCard(
                id = ATTACHED_PREFERENCE_CARD, fields = fields, updatedAt = 300, version = 3
            )
            val canonical = attached.copy(id = PREFERENCE_CARD, version = 4)
            val full = canonical.toPreferenceDto()
            val v16 = full.copy(dislikedTreats = null, dislikedFlowers = null, dislikedFragrances = null)
            for (legacy in listOf(v16.copy(shoeSize = null), v16, full.copy(dislikedFlowers = null))) {
                PreferenceEngineFixture().use { fixture ->
                    fixture.connect()
                    fixture.preferences.replace(attached)
                    fixture.preferences.onMerge = { items, _ ->
                        items.singleOrNull()?.let { fixture.preferences.replace(it) }
                    }
                    val legacyReply = fixture.reply(ChangesDto(partnerPreferences = listOf(legacy), serverTime = 11))
                    fixture.pushReply = { legacyReply }

                    assertIs<SyncResult.Success>(fixture.engine.syncOnce())

                    assertEquals(attached.toPreferenceDto(), fixture.pushes.single().changes.partnerPreferences.single())
                    assertEquals(listOf(canonical), fixture.preferences.observeAllIncludingDeleted().first())
                    assertTrue(fixture.settings.acknowledgements(PREFERENCE_PAIR).isEmpty())
                    assertEquals(1, fixture.pending.count())

                    fixture.pullReply = legacyReply
                    fixture.pushReply = { fixture.reply(ChangesDto(serverTime = 11)) }
                    assertIs<SyncResult.Success>(fixture.recreateEngine().syncOnce())
                    assertEquals(2, fixture.pushes.size, "Incomplete pull must neither acknowledge nor bump the version")
                    assertEquals(full, fixture.pushes.last().changes.partnerPreferences.single())
                    assertEquals(1, fixture.pending.count())

                    fixture.pullReply = fixture.reply(ChangesDto(serverTime = 11))
                    fixture.pushReply = { fixture.reply(ChangesDto(partnerPreferences = listOf(full), serverTime = 12)) }
                    assertIs<SyncResult.Success>(fixture.engine.syncOnce())
                    assertEquals(full, fixture.pushes.last().changes.partnerPreferences.single())
                    assertEquals(mapOf("$PREFERENCE_PAIR/preferences/$PREFERENCE_CARD" to 300L),
                        fixture.settings.acknowledgements(PREFERENCE_PAIR))
                    assertEquals(0, fixture.pending.count())
                }
            }
        }
    }

    @Test
    fun `upgraded server storing a legacy revision receives only missing changes including clears`() = runBlocking {
        val v15 = PreferenceFields(clothingSize = "L", treats = "Лимон", avoid = "Орехи")
        val v16 = v15.copy(shoeSize = "EU 39")
        for ((edited, stored) in listOf(
            v15 to v15, v16 to v15, v16 to v16,
            v16.copy(dislikedTreats = "Кофе") to v16,
            v16.copy(dislikedFlowers = "Розы") to v16,
            v16 to v16.copy(dislikedFragrances = "Мускус")
        )) {
            PreferenceEngineFixture().use { fixture ->
                fixture.connect()
                val local = preferenceCard(fields = edited)
                fixture.preferences.replace(local)
                fixture.preferences.onMerge = { items, _ -> fixture.preferences.persistAccepted(items) }
                fixture.settings.setLastServerTime(11)
                fixture.pullReply = fixture.reply(ChangesDto(serverTime = 11))
                fixture.pushReply = { request ->
                    val sent = request.changes.partnerPreferences.single()
                    if (sent.version == local.version) {
                        // После миграции версия, updatedAt и ревизия в БД не меняются.
                        fixture.pullReply = fixture.reply(ChangesDto(
                            partnerPreferences = listOf(local.copy(fields = stored).toPreferenceDto()), serverTime = 11
                        ))
                        fixture.reply(ChangesDto(serverTime = 11))
                    } else {
                        fixture.reply(ChangesDto(partnerPreferences = listOf(sent), serverTime = 12))
                    }
                }

                assertIs<SyncResult.Success>(fixture.recreateEngine().syncOnce())

                assertEquals(listOf("/v1/sync?since=11", "/v1/sync?since=0"),
                    fixture.requests.filter { it.method == "GET" }.map { it.path })
                val confirmed = if (edited == stored) local else local.copy(version = local.version + 1)
                val expectedPushes = if (edited == stored) listOf(local) else listOf(local, confirmed)
                assertEquals(expectedPushes.map { it.toPreferenceDto() },
                    fixture.pushes.flatMap { it.changes.partnerPreferences })
                assertEquals(listOf(confirmed), fixture.preferences.observeAllIncludingDeleted().first())
                assertEquals(0, fixture.pending.count())
            }
        }
    }

    @Test
    fun `upgraded push echo retries the canonical id and keeps the partner changes from the first delta`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            val local = preferenceCard(id = ATTACHED_PREFERENCE_CARD)
            val stored = local.toPreferenceDto().copy(id = PREFERENCE_CARD, dislikedTreats = "", dislikedFragrances = "")
            val partner = preferenceCard(id = PARTNER_CARD, owner = PREFERENCE_PARTNER)
            val expected = local.copy(id = PREFERENCE_CARD, version = local.version + 1)
            fixture.preferences.replace(local)
            fixture.preferences.onMerge = { items, _ ->
                if (items.isNotEmpty()) fixture.preferences.replace(*items.toTypedArray())
            }
            fixture.pushReply = { request ->
                val sent = request.changes.partnerPreferences.single()
                if (sent.version == local.version) {
                    fixture.reply(ChangesDto(partnerPreferences = listOf(stored, partner.toPreferenceDto()), serverTime = 11))
                } else {
                    fixture.reply(ChangesDto(partnerPreferences = listOf(sent), serverTime = 12))
                }
            }

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            assertEquals(listOf(local.toPreferenceDto(), expected.toPreferenceDto()),
                fixture.pushes.flatMap { it.changes.partnerPreferences })
            assertEquals(setOf(partner, expected), fixture.preferences.observeAllIncludingDeleted().first().toSet())
            assertEquals(11L, fixture.settings.current().lastServerTime)
            assertEquals(0, fixture.pending.count())
        }
    }

    @Test
    fun `server upgrade retry stops if the user edited a dislike during the first push`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            val local = preferenceCard()
            val edited = local.copy(fields = local.fields.copy(dislikedFlowers = ""), updatedAt = 101, version = 2)
            fixture.preferences.replace(local)
            fixture.pushReply = {
                fixture.preferences.replace(edited)
                val stored = local.toPreferenceDto().copy(dislikedTreats = "")
                fixture.reply(ChangesDto(partnerPreferences = listOf(stored), serverTime = 11))
            }

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            assertEquals(1, fixture.pushes.size)
            assertEquals(listOf(edited), fixture.preferences.observeAllIncludingDeleted().first())
            assertEquals(1, fixture.pending.count())
        }
    }

    @Test
    fun `legacy partner pull preserves extensions only in the same pair and never on deletion`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            val partner = preferenceCard(id = PARTNER_CARD, owner = PREFERENCE_PARTNER)
            fixture.preferences.replace(
                partner,
                partner.copy(id = STALE_PARTNER_CARD, pairId = OTHER_PREFERENCE_PAIR,
                    fields = PreferenceFields(shoeSize = "Не из этой пары", dislikedTreats = "Чужое"))
            )
            fixture.preferences.onMerge = { items, _ -> fixture.preferences.persistAccepted(items) }
            val legacy = PartnerPreferencesDto(
                id = PARTNER_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_PARTNER,
                sizes = "  L / 42\nбренд  ", updatedAt = 101, version = 2
            )
            fixture.pullReply = fixture.reply(ChangesDto(partnerPreferences = listOf(legacy), serverTime = 11))

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            val preserved = PreferenceFields(
                clothingSize = legacy.sizes, shoeSize = partner.fields.shoeSize,
                dislikedTreats = partner.fields.dislikedTreats, dislikedFlowers = partner.fields.dislikedFlowers,
                dislikedFragrances = partner.fields.dislikedFragrances
            )
            assertEquals(preserved, fixture.preferences.merges.single().items.single().fields)
            val deleted = legacy.copy(sizes = "", updatedAt = 102, version = 3, deletedAt = 102)
            fixture.pullReply = fixture.reply(ChangesDto(partnerPreferences = listOf(deleted), serverTime = 12))
            assertIs<SyncResult.Success>(fixture.engine.syncOnce())
            assertEquals(PreferenceFields(), fixture.preferences.merges.last().items.single().fields)
            assertTrue(fixture.pushes.isEmpty())
            assertEquals(0, fixture.pending.count())
        }
    }

    @Test
    fun `partial partner pull and push apply explicit clears and reuse only that partner's missing values`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            val own = preferenceCard(fields = PreferenceFields(dislikedTreats = "Моё", dislikedFlowers = "Мои"))
            val partner = preferenceCard(id = PARTNER_CARD, owner = PREFERENCE_PARTNER)
            fixture.preferences.replace(own, partner)
            fixture.preferences.onMerge = { items, _ -> fixture.preferences.persistAccepted(items) }
            val pulled = partner.toPreferenceDto().copy(
                shoeSize = "", dislikedTreats = null, dislikedFlowers = "", dislikedFragrances = "Сосна",
                updatedAt = 101, version = 2
            )
            val pushed = pulled.copy(
                dislikedTreats = "", dislikedFlowers = null, dislikedFragrances = null, updatedAt = 102, version = 3
            )
            fixture.pullReply = fixture.reply(ChangesDto(partnerPreferences = listOf(pulled), serverTime = 10))
            fixture.pushReply = { request ->
                fixture.reply(ChangesDto(partnerPreferences = request.changes.partnerPreferences + pushed, serverTime = 11))
            }

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            val afterPull = partner.fields.copy(shoeSize = "", dislikedFlowers = "", dislikedFragrances = "Сосна")
            assertEquals(afterPull, fixture.preferences.merges.first().items.single().fields)
            val afterPush = fixture.preferences.observeAllIncludingDeleted().first().single { it.id == PARTNER_CARD }
            assertEquals(afterPull.copy(dislikedTreats = ""), afterPush.fields)
            assertEquals(listOf(own.toPreferenceDto()), fixture.pushes.single().changes.partnerPreferences)
            assertEquals(mapOf("$PREFERENCE_PAIR/preferences/$PREFERENCE_CARD" to own.updatedAt),
                fixture.settings.acknowledgements(PREFERENCE_PAIR))
        }
    }

    @Test
    fun `only own card in the active pair is counted and sent even when repository exposes other scopes`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.replace(
                preferenceCard(),
                preferenceCard(id = PARTNER_CARD, owner = PREFERENCE_PARTNER),
                preferenceCard(id = STALE_CARD, pairId = OTHER_PREFERENCE_PAIR),
                preferenceCard(id = STALE_PARTNER_CARD, pairId = OTHER_PREFERENCE_PAIR, owner = PREFERENCE_PARTNER)
            )
            assertEquals(1, fixture.pending.count())

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            val outgoing = fixture.pushes.single().changes
            assertEquals(1, outgoing.size)
            assertEquals(listOf(PartnerPreferencesDto(
                id = PREFERENCE_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_OWNER,
                sizes = "  M / 38  ", shoeSize = "  39 EU  ", treats = "Шоколад\nБез орехов", flowers = "Пионы 🌸",
                fragrances = "Цитрус", avoid = "Лилии", note = "Оставить пробелы\n",
                dislikedTreats = "  Кофе\nИзюм  ", dislikedFlowers = "Розы 🌹", dislikedFragrances = "Ваниль",
                updatedAt = 100, version = 1, extra = emptyMap()
            )), outgoing.partnerPreferences)
            assertEquals(mapOf("$PREFERENCE_PAIR/preferences/$PREFERENCE_CARD" to 100L),
                fixture.settings.acknowledgements(PREFERENCE_PAIR))
            assertEquals(0, fixture.pending.count())

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())
            assertEquals(1, fixture.pushes.size)
        }
    }

    @Test
    fun `own tombstone remains outgoing until its exact deletion is acknowledged`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.replace(preferenceCard(fields = PreferenceFields(), updatedAt = 150, version = 3)
                .copy(deletedAt = 149))
            assertEquals(1, fixture.pending.count())

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            assertEquals(PartnerPreferencesDto(
                id = PREFERENCE_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_OWNER,
                shoeSize = "", dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = "",
                updatedAt = 150, deletedAt = 149, version = 3, extra = emptyMap()
            ), fixture.pushes.single().changes.partnerPreferences.single())
            assertEquals(0, fixture.pending.count())
        }
    }

    @Test
    fun `response for a superseded version leaves an edit made during push unacknowledged`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.replace(preferenceCard())
            val edited = preferenceCard(fields = PreferenceFields(), updatedAt = 200, version = 2)
            fixture.pushReply = { request ->
                fixture.preferences.replace(edited)
                fixture.reply(ChangesDto(partnerPreferences = request.changes.partnerPreferences, serverTime = 11))
            }

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            assertEquals(100L, fixture.pushes.single().changes.partnerPreferences.single().updatedAt)
            assertEquals(listOf(edited), fixture.preferences.observeAllIncludingDeleted().first())
            assertTrue(fixture.settings.acknowledgements(PREFERENCE_PAIR).isEmpty())
            assertEquals(1, fixture.pending.count())
            fixture.pushReply = { request ->
                fixture.reply(ChangesDto(partnerPreferences = request.changes.partnerPreferences, serverTime = 12))
            }

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            assertEquals(PartnerPreferencesDto(
                id = PREFERENCE_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_OWNER,
                shoeSize = "", dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = "",
                updatedAt = 200, version = 2, extra = emptyMap()
            ), fixture.pushes[1].changes.partnerPreferences.single())
            assertEquals(200L, fixture.settings.acknowledgements(PREFERENCE_PAIR)["$PREFERENCE_PAIR/preferences/$PREFERENCE_CARD"])
            assertEquals(0, fixture.pending.count())
            assertIs<SyncResult.Success>(fixture.engine.syncOnce())
            assertEquals(2, fixture.pushes.size)
        }
    }

    @Test
    fun `same timestamp payload rejected by merge never acknowledges the card in pull or push`() = runBlocking {
        for (badPull in listOf(false, true)) {
            PreferenceEngineFixture().use { fixture ->
                fixture.connect()
                val local = preferenceCard()
                fixture.preferences.replace(local)
                val badEcho = PartnerPreferencesDto(
                    id = PREFERENCE_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_OWNER,
                    sizes = "  M / 38  ", shoeSize = "  39 EU  ", treats = "Шоколад\nБез орехов", flowers = "Пионы 🌸",
                    fragrances = "Цитрус", avoid = "Лилии", note = "Сервер вернул другое содержимое",
                    dislikedTreats = "  Кофе\nИзюм  ", dislikedFlowers = "Розы 🌹", dislikedFragrances = "Ваниль",
                    updatedAt = 100, version = 1
                )
                if (badPull) fixture.pullReply = fixture.reply(ChangesDto(partnerPreferences = listOf(badEcho), serverTime = 10))
                fixture.pushReply = { fixture.reply(ChangesDto(partnerPreferences = listOf(badEcho), serverTime = 11)) }

                assertIs<SyncResult.Success>(fixture.engine.syncOnce())

                assertEquals(1, fixture.pushes.size, "A rejected pull must not suppress the outgoing card")
                assertEquals(100L, fixture.pushes.single().changes.partnerPreferences.single().updatedAt)
                assertEquals("Оставить пробелы\n", fixture.pushes.single().changes.partnerPreferences.single().note)
                assertEquals(badEcho.toPreferenceDomain(), fixture.preferences.merges.last().items.single())
                assertEquals(listOf(local), fixture.preferences.observeAllIncludingDeleted().first())
                assertTrue(fixture.settings.acknowledgements(PREFERENCE_PAIR).isEmpty())
                assertEquals(1, fixture.pending.count())

                fixture.pullReply = fixture.reply(ChangesDto(serverTime = 11))
                fixture.pushReply = { request ->
                    fixture.reply(ChangesDto(partnerPreferences = request.changes.partnerPreferences, serverTime = 12))
                }
                assertIs<SyncResult.Success>(fixture.engine.syncOnce())

                assertEquals(2, fixture.pushes.size)
                assertEquals(fixture.pushes[0].changes, fixture.pushes[1].changes)
                assertEquals(mapOf("$PREFERENCE_PAIR/preferences/$PREFERENCE_CARD" to 100L),
                    fixture.settings.acknowledgements(PREFERENCE_PAIR))
                assertEquals(0, fixture.pending.count())
            }
        }
    }

    @Test
    fun `pull forwards every partner field and then explicit empty fields with the current access`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.onMerge = { items, _ -> fixture.preferences.persistAccepted(items) }
            fixture.pullReply = fixture.reply(ChangesDto(partnerPreferences = listOf(PartnerPreferencesDto(
                id = PARTNER_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_PARTNER,
                sizes = "L", treats = "Чай", flowers = "Пионы", fragrances = "Кедр", avoid = "Орехи",
                dislikedTreats = "Лимон", dislikedFlowers = "Гвоздики", dislikedFragrances = "Мята",
                note = "  Не обрезать\n", shoeSize = "41 EU", updatedAt = 300, version = 4,
                extra = mapOf("brands" to "Brand", "ringSize" to "18")
            )), serverTime = 21))

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            val fullCard = PartnerPreferences(
                id = PARTNER_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_PARTNER,
                fields = PreferenceFields(
                    "L", "Чай", "Пионы", "Кедр", "Орехи", "  Не обрезать\n", shoeSize = "41 EU",
                    dislikedTreats = "Лимон", dislikedFlowers = "Гвоздики", dislikedFragrances = "Мята",
                    extra = mapOf("brands" to "Brand", "ringSize" to "18")
                ),
                updatedAt = 300, version = 4
            )
            assertEquals(listOf(fullCard), fixture.preferences.merges.single().items)
            assertEquals(listOf(fullCard), fixture.preferences.observeAllIncludingDeleted().first())
            assertEquals(PreferenceAccess(PREFERENCE_OWNER, PREFERENCE_PAIR, true), fixture.preferences.merges.single().access)
            assertEquals(mapOf("$PREFERENCE_PAIR/preferences/$PARTNER_CARD" to 300L),
                fixture.settings.acknowledgements(PREFERENCE_PAIR))
            assertEquals(0, fixture.pending.count())
            fixture.pullReply = fixture.reply(ChangesDto(partnerPreferences = listOf(PartnerPreferencesDto(
                id = PARTNER_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_PARTNER,
                shoeSize = "", dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = "",
                updatedAt = 301, version = 5, extra = emptyMap()
            )), serverTime = 22))

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            val clearedCard = PartnerPreferences(
                id = PARTNER_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_PARTNER,
                fields = PreferenceFields(), updatedAt = 301, version = 5
            )
            assertEquals(listOf(clearedCard), fixture.preferences.merges[1].items)
            assertEquals(listOf(clearedCard), fixture.preferences.observeAllIncludingDeleted().first())
            assertEquals(mapOf("$PREFERENCE_PAIR/preferences/$PARTNER_CARD" to 301L),
                fixture.settings.acknowledgements(PREFERENCE_PAIR))
            assertEquals(0, fixture.pending.count())
            assertTrue(fixture.pushes.isEmpty())
        }
    }

    @Test
    fun `push response forwards a cleared partner card without restoring cached fields`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.replace(preferenceCard(), preferenceCard(id = PARTNER_CARD, owner = PREFERENCE_PARTNER))
            fixture.preferences.onMerge = { items, _ -> fixture.preferences.persistAccepted(items) }
            fixture.pushReply = { request -> fixture.reply(ChangesDto(
                partnerPreferences = request.changes.partnerPreferences + PartnerPreferencesDto(
                    id = PARTNER_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_PARTNER,
                    shoeSize = "", dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = "",
                    updatedAt = 400, version = 6, extra = emptyMap()
                ), serverTime = 23
            )) }

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            val responseMerge = fixture.preferences.merges.last()
            val clearedPartner = PartnerPreferences(
                id = PARTNER_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_PARTNER,
                fields = PreferenceFields(), updatedAt = 400, version = 6
            )
            assertEquals(clearedPartner, responseMerge.items.single { it.id == PARTNER_CARD })
            assertEquals(listOf(preferenceCard(), clearedPartner), fixture.preferences.observeAllIncludingDeleted().first())
            assertEquals(PreferenceAccess(PREFERENCE_OWNER, PREFERENCE_PAIR, true), responseMerge.access)
            assertEquals(mapOf(
                "$PREFERENCE_PAIR/preferences/$PREFERENCE_CARD" to 100L,
                "$PREFERENCE_PAIR/preferences/$PARTNER_CARD" to 400L
            ), fixture.settings.acknowledgements(PREFERENCE_PAIR))
            assertEquals(0, fixture.pending.count())
        }
    }

    @Test
    fun `leave clears access before requesting partner cache removal and prevents further sync`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.replace(preferenceCard(), preferenceCard(id = PARTNER_CARD, owner = PREFERENCE_PARTNER))

            fixture.controller.leavePair()

            assertEquals(1, fixture.leaveRequests)
            assertEquals(listOf(PreferenceAccess(PREFERENCE_OWNER)), fixture.preferences.detachedAccess)
            assertEquals(PreferenceAccess(PREFERENCE_OWNER), fixture.session.current())
            assertEquals("", fixture.settings.current().deviceToken)
            assertFalse(fixture.settings.current().enabled)
            assertEquals(0, fixture.pending.count())
            assertEquals(SyncResult.NotConfigured, fixture.engine.syncOnce())
            assertTrue(fixture.pushes.isEmpty())
        }
    }

    @Test
    fun `failed leave cleanup is recovered by a new engine before rejoining the same pair`() = runBlocking {
        for (failurePoint in listOf("credentials", "room", "finish")) {
            PreferenceEngineFixture().use { fixture ->
                fixture.connect()
                val original = preferenceCard()
                val partner = preferenceCard(id = PARTNER_CARD, owner = PREFERENCE_PARTNER)
                val draft = preferenceCard(id = DRAFT_PREFERENCE_CARD, pairId = LOCAL_PREFERENCE_PAIR,
                    updatedAt = 200, version = 2)
                val attached = preferenceCard(id = ATTACHED_PREFERENCE_CARD, updatedAt = 300, version = 3)
                fixture.preferences.replace(original, partner)
                fixture.preferences.onDetach = { fixture.preferences.replace(draft) }
                val pairKey = stringPreferencesKey("pair_id")
                val detachKey = booleanPreferencesKey("pending_preference_detach")
                when (failurePoint) {
                    "credentials" -> fixture.dataStore.rejectUpdate = { before, after ->
                        before[pairKey] != null && after[pairKey] == null
                    }
                    "room" -> fixture.preferences.onDetach = { throw IOException("Room detach failed") }
                    "finish" -> fixture.dataStore.rejectUpdate = { before, after ->
                        before[detachKey] == true && after[detachKey] != true
                    }
                }
                fixture.beforeRequest = { _, path ->
                    assertEquals("/v1/pairs/leave", path)
                    runBlocking {
                        assertTrue(fixture.settings.pendingPreferenceDetach(), "Journal must precede server leave")
                        assertEquals("", fixture.settings.current().deviceToken)
                    }
                }

                assertFailsWith<IOException> { fixture.controller.leavePair() }

                assertTrue(fixture.settings.pendingPreferenceDetach())
                assertEquals(PreferenceAccess(PREFERENCE_OWNER), fixture.session.current())
                assertEquals("Bearer test-token", fixture.requests.single().headers["authorization"])
                val blocked = fixture.recreateController()
                assertIs<SyncResult.Error>(blocked.syncNow())
                assertIs<SyncResult.Error>(blocked.joinPair("ABCD"))
                assertIs<SyncResult.Error>(blocked.createPair("А", "Б"))
                assertEquals(1, fixture.requests.size, "Pending cleanup must block all subsequent HTTP")
                assertTrue(fixture.settings.pendingPreferenceDetach())

                fixture.dataStore.rejectUpdate = null
                fixture.preferences.onDetach = { fixture.preferences.replace(draft) }
                fixture.preferences.onAttach = { pairId ->
                    assertEquals(PREFERENCE_PAIR, pairId)
                    fixture.preferences.replace(attached)
                }
                fixture.joinedPairId = PREFERENCE_PAIR
                fixture.beforeRequest = { method, path ->
                    runBlocking { assertFalse(fixture.settings.pendingPreferenceDetach()) }
                    if (method == "POST" && path == "/v1/pairs/join") runBlocking {
                        assertEquals(listOf(draft), fixture.preferences.observeAllIncludingDeleted().first())
                        assertEquals(PreferenceAccess(PREFERENCE_OWNER), fixture.session.current())
                    }
                }
                val serverTombstone = PartnerPreferencesDto(
                    id = PREFERENCE_CARD, pairId = PREFERENCE_PAIR, ownerDeviceId = PREFERENCE_OWNER,
                    shoeSize = "", dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = "",
                    updatedAt = 150, deletedAt = 150, version = 2
                )
                fixture.pullReply = fixture.reply(ChangesDto(partnerPreferences = listOf(serverTombstone), serverTime = 20))

                assertIs<SyncResult.Success>(fixture.recreateController().joinPair("ABCD"))

                assertFalse(fixture.settings.pendingPreferenceDetach())
                assertEquals(1, fixture.leaveRequests)
                assertEquals(1, fixture.joinRequests)
                assertEquals(listOf(attached), fixture.preferences.observeAllIncludingDeleted().first())
                val outgoing = fixture.pushes.single().changes.partnerPreferences.single()
                assertEquals(ATTACHED_PREFERENCE_CARD, outgoing.id)
                assertEquals(PREFERENCE_PAIR, outgoing.pairId)
                assertEquals(original.fields, outgoing.toPreferenceDomain().fields)
                assertEquals(3L, outgoing.version)
                assertEquals(mapOf("$PREFERENCE_PAIR/preferences/$ATTACHED_PREFERENCE_CARD" to 300L),
                    fixture.settings.acknowledgements(PREFERENCE_PAIR))
                assertEquals(0, fixture.pending.count())
            }
        }
    }

    @Test
    fun `401 cleanup failure remains journaled and a restarted engine detaches before another pull`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.replace(preferenceCard(), preferenceCard(id = PARTNER_CARD, owner = PREFERENCE_PARTNER))
            fixture.pullReply = 401 to """{"error":"unauthorized"}"""
            fixture.preferences.onDetach = { throw IOException("Room detach failed") }

            val failed = assertIs<SyncResult.Error>(fixture.engine.syncOnce())

            assertEquals(401, assertIs<SyncException>(failed.cause).statusCode)
            assertTrue(fixture.settings.pendingPreferenceDetach())
            assertEquals(PreferenceAccess(PREFERENCE_OWNER), fixture.session.current())
            assertIs<SyncResult.Error>(fixture.recreateEngine().syncOnce())
            assertEquals(1, fixture.requests.size)
            val draft = preferenceCard(id = DRAFT_PREFERENCE_CARD, pairId = LOCAL_PREFERENCE_PAIR,
                updatedAt = 200, version = 2)
            fixture.preferences.onDetach = { fixture.preferences.replace(draft) }

            assertEquals(SyncResult.NotConfigured, fixture.recreateEngine().syncOnce())

            assertFalse(fixture.settings.pendingPreferenceDetach())
            assertEquals(listOf(draft), fixture.preferences.observeAllIncludingDeleted().first())
            assertEquals(1, fixture.requests.size)
            assertEquals("", fixture.settings.current().deviceToken)
            assertEquals(0, fixture.pending.count())
        }
    }

    @Test
    fun `server replacement failure hides old access and cleanup must finish before creating a pair`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.replace(preferenceCard(), preferenceCard(id = PARTNER_CARD, owner = PREFERENCE_PARTNER))
            fixture.preferences.onDetach = { throw IOException("Room detach failed") }

            assertFailsWith<IOException> { fixture.controller.setServerUrl("https://replacement.example.test") }

            assertTrue(fixture.settings.pendingPreferenceDetach())
            assertEquals(PreferenceAccess(PREFERENCE_OWNER), fixture.session.current())
            assertTrue(fixture.requests.isEmpty())
            assertIs<SyncResult.Error>(fixture.recreateController().createPair("А", "Б"))
            assertTrue(fixture.requests.isEmpty())
            val draft = preferenceCard(id = DRAFT_PREFERENCE_CARD, pairId = LOCAL_PREFERENCE_PAIR,
                updatedAt = 200, version = 2)
            fixture.preferences.onDetach = { fixture.preferences.replace(draft) }
            fixture.beforeRequest = { method, path ->
                if (method == "POST" && path == "/v1/pairs") runBlocking {
                    assertFalse(fixture.settings.pendingPreferenceDetach())
                    assertEquals(listOf(draft), fixture.preferences.observeAllIncludingDeleted().first())
                    assertEquals(PreferenceAccess(PREFERENCE_OWNER), fixture.session.current())
                }
            }

            assertIs<SyncResult.Success>(fixture.recreateController().createPair("А", "Б"))

            assertFalse(fixture.settings.pendingPreferenceDetach())
            assertEquals(1, fixture.createRequests)
            assertEquals(listOf(draft), fixture.preferences.observeAllIncludingDeleted().first())
        }
    }

    @Test
    fun `sync and leave send the same stable preference proof without persisting it in DataStore`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.replace(preferenceCard())

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())
            fixture.controller.leavePair()

            val requests = fixture.requests
            assertEquals(listOf("GET", "POST", "POST"), requests.map { it.method })
            assertEquals(listOf("/v1/sync", "/v1/sync", "/v1/pairs/leave"), requests.map { it.path.substringBefore('?') })
            val proof = assertNotNull(requests.first().headers["x-preference-key"])
            assertTrue(proof.matches(Regex("[0-9a-fA-F]{64}")))
            assertEquals(List(3) { proof }, requests.map { it.headers["x-preference-key"] })
            assertEquals(List(3) { PREFERENCE_OWNER }, requests.map { it.headers["x-device-id"] })
            assertEquals(List(3) { "Bearer test-token" }, requests.map { it.headers["authorization"] })
            assertFalse(fixture.dataStore.snapshot.asMap().values.any { it.toString().contains(proof) })
            assertEquals(proof, SyncSettingsStore(fixture.dataStore, fixture.vault).preferenceKey())
        }
    }

    @Test
    fun `401 from either pull or push revokes partner access and requests cache removal`() = runBlocking {
        for (rejectPush in listOf(false, true)) {
            PreferenceEngineFixture().use { fixture ->
                fixture.connect()
                fixture.preferences.replace(preferenceCard(), preferenceCard(id = PARTNER_CARD, owner = PREFERENCE_PARTNER))
                if (rejectPush) fixture.pushReply = { 401 to """{"error":"unauthorized"}""" }
                else fixture.pullReply = 401 to """{"error":"unauthorized"}"""

                val result = assertIs<SyncResult.Error>(fixture.engine.syncOnce())

                assertEquals(401, assertIs<SyncException>(result.cause).statusCode)
                assertEquals(listOf(PreferenceAccess(PREFERENCE_OWNER)), fixture.preferences.detachedAccess)
                assertEquals(PreferenceAccess(PREFERENCE_OWNER), fixture.session.state.first())
                assertEquals("", fixture.settings.current().deviceToken)
                assertEquals(0L, fixture.settings.current().lastServerTime)
                assertTrue(fixture.settings.acknowledgements(PREFERENCE_PAIR).isEmpty())
                assertEquals(0, fixture.pending.count())
                assertEquals(if (rejectPush) 1 else 0, fixture.pushes.size)
                assertEquals(SyncResult.NotConfigured, fixture.engine.syncOnce())
            }
        }
    }

    @Test
    fun `first sync initializes the owner before taking the access snapshot passed to merge`() = runBlocking {
        PreferenceEngineFixture(initialDeviceId = "").use { fixture ->
            fixture.connect()
            assertEquals("", fixture.settings.current().localDeviceId)

            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            val owner = fixture.settings.current().localDeviceId
            assertTrue(owner.isNotBlank())
            assertEquals(PreferenceAccess(owner, PREFERENCE_PAIR, true), fixture.preferences.merges.single().access)
            assertEquals(owner, fixture.session.current().ownerDeviceId)
            assertTrue(fixture.pushes.isEmpty())
        }
    }

    @Test
    fun `failed join commit hides mixed credentials and a recreated engine recovers the journal before HTTP`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.replace(preferenceCard())
            val journalKey = stringPreferencesKey("pending_pair_join")
            fixture.dataStore.rejectUpdate = { before, after -> before[journalKey] != null && after[journalKey] == null }

            assertIs<SyncResult.Error>(fixture.controller.joinPair("EFGH"))

            val pending = assertNotNull(fixture.settings.pendingPairJoin())
            assertEquals(OTHER_PREFERENCE_PAIR, pending.pairId)
            assertEquals("joined-device-token", pending.deviceToken)
            val journal = assertNotNull(fixture.dataStore.snapshot[journalKey])
            assertFalse(journal.contains("joined-device-token"))
            assertEquals(PREFERENCE_PAIR, fixture.settings.current().pairId)
            assertEquals("", fixture.settings.current().deviceToken)
            assertEquals(PreferenceAccess(PREFERENCE_OWNER), fixture.session.current())
            assertEquals(0, fixture.pending.count())
            assertEquals(1, fixture.joinRequests)
            assertEquals(listOf("/v1/pairs/join"), fixture.requests.map { it.path })

            assertIs<SyncResult.Error>(fixture.recreateEngine().syncOnce())
            assertEquals(listOf("/v1/pairs/join"), fixture.requests.map { it.path })
            assertEquals(pending, fixture.settings.pendingPairJoin())
            fixture.dataStore.rejectUpdate = null

            assertIs<SyncResult.Success>(fixture.recreateEngine().syncOnce())

            assertNull(fixture.settings.pendingPairJoin())
            assertEquals("", fixture.vault.readStaged())
            assertEquals(OTHER_PREFERENCE_PAIR, fixture.settings.current().pairId)
            assertEquals("joined-device-token", fixture.settings.current().deviceToken)
            assertEquals(PreferenceAccess(PREFERENCE_OWNER, OTHER_PREFERENCE_PAIR, true), fixture.session.current())
            assertEquals(listOf(OTHER_PREFERENCE_PAIR), fixture.preferences.attachedPairs)
            assertEquals(1, fixture.joinRequests)
            assertEquals(2, fixture.requests.size)
            assertEquals("Bearer joined-device-token", fixture.requests.last().headers["authorization"])
            assertTrue(fixture.pushes.isEmpty())
        }
    }

    @Test
    fun `response from a replaced pair neither merges nor acknowledges the old outgoing card`() = runBlocking {
        PreferenceEngineFixture().use { fixture ->
            fixture.connect()
            fixture.preferences.replace(preferenceCard())
            fixture.pushReply = { request ->
                runBlocking { fixture.settings.saveCredentials(OTHER_PREFERENCE_PAIR, "replacement-token", "EFGH") }
                fixture.reply(ChangesDto(partnerPreferences = request.changes.partnerPreferences, serverTime = 50))
            }

            assertIs<SyncResult.Error>(fixture.engine.syncOnce())

            assertEquals(OTHER_PREFERENCE_PAIR, fixture.settings.current().pairId)
            assertTrue(fixture.settings.acknowledgements(PREFERENCE_PAIR).isEmpty())
            assertTrue(fixture.settings.acknowledgements(OTHER_PREFERENCE_PAIR).isEmpty())
            assertTrue(fixture.preferences.merges.flatMap { it.items }.isEmpty())
            assertTrue(fixture.preferences.detachedAccess.isEmpty())
            assertEquals(0L, fixture.settings.current().lastServerTime)
            assertEquals(0, fixture.pending.count())
        }
    }
}

private const val PREFERENCE_OWNER = "11111111-1111-4111-8111-111111111111"
private const val PREFERENCE_PARTNER = "22222222-2222-4222-8222-222222222222"
private const val PREFERENCE_PAIR = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
private const val OTHER_PREFERENCE_PAIR = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
private const val PREFERENCE_CARD = "33333333-3333-4333-8333-333333333333"
private const val PARTNER_CARD = "44444444-4444-4444-8444-444444444444"
private const val STALE_CARD = "55555555-5555-4555-8555-555555555555"
private const val STALE_PARTNER_CARD = "66666666-6666-4666-8666-666666666666"
private const val DRAFT_PREFERENCE_CARD = "77777777-7777-4777-8777-777777777777"
private const val ATTACHED_PREFERENCE_CARD = "88888888-8888-4888-8888-888888888888"
private const val LOCAL_PREFERENCE_PAIR = "cccccccc-cccc-4ccc-8ccc-cccccccccccc"

private fun preferenceCard(
    id: String = PREFERENCE_CARD,
    pairId: String = PREFERENCE_PAIR,
    owner: String = PREFERENCE_OWNER,
    fields: PreferenceFields = PreferenceFields(
        "  M / 38  ", "Шоколад\nБез орехов", "Пионы 🌸", "Цитрус", "Лилии", "Оставить пробелы\n",
        shoeSize = "  39 EU  ", dislikedTreats = "  Кофе\nИзюм  ", dislikedFlowers = "Розы 🌹", dislikedFragrances = "Ваниль"
    ),
    updatedAt: Long = 100,
    version: Long = 1
) = PartnerPreferences(id, pairId, owner, fields, updatedAt, version = version)

private class PreferenceEngineFixture(initialDeviceId: String = PREFERENCE_OWNER) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val dataStore = PreferenceEngineDataStore(initialDeviceId)
    val vault = InMemoryTokenVault()
    val settings = SyncSettingsStore(dataStore, vault)
    val session = SyncPreferenceSession(settings)
    val preferences = PreferenceRepositoryProbe(session)
    val pushes = CopyOnWriteArrayList<PushRequestDto>()
    val requests = CopyOnWriteArrayList<PreferenceHttpRequest>()
    var leaveRequests = 0
        private set
    var joinRequests = 0
        private set
    var createRequests = 0
        private set
    var joinedPairId = OTHER_PREFERENCE_PAIR
    var beforeRequest: ((String, String) -> Unit)? = null
    var pullReply = 200 to """{"serverTime":10,"changes":{}}"""
    var pushReply: (PushRequestDto) -> kotlin.Pair<Int, String> = { request ->
        reply(ChangesDto(partnerPreferences = request.changes.partnerPreferences, serverTime = 11))
    }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
    private val server = PreferenceSyncHttpServer { method, path, headers, body ->
        requests += PreferenceHttpRequest(method, path, headers)
        beforeRequest?.invoke(method, path.substringBefore('?'))
        when (method to path.substringBefore('?')) {
            "GET" to "/v1/sync" -> pullReply
            "POST" to "/v1/sync" -> {
                val request = json.decodeFromString(PushRequestDto.serializer(), body)
                pushes += request
                pushReply(request)
            }
            "POST" to "/v1/pairs/leave" -> { leaveRequests++; 200 to "{}" }
            "POST" to "/v1/pairs/join" -> {
                joinRequests++
                200 to json.encodeToString(PairCredentialsDto.serializer(), PairCredentialsDto(
                    pairId = joinedPairId, deviceToken = "joined-device-token", inviteCode = "EFGH"
                ))
            }
            "POST" to "/v1/pairs" -> {
                createRequests++
                200 to json.encodeToString(PairCredentialsDto.serializer(), PairCredentialsDto(
                    pairId = OTHER_PREFERENCE_PAIR, deviceToken = "created-device-token", inviteCode = "EFGH"
                ))
            }
            else -> error("Unexpected HTTP request: $method $path")
        }
    }
    private val profile = MutableStateFlow<Pair?>(null)
    private val pairs = object : PairRepository {
        override fun observe(): Flow<Pair?> = profile
        override suspend fun current(): Pair? = profile.value
        override suspend fun save(pair: Pair) { profile.value = pair }
        override suspend fun promoteLocalPair(sourceId: String, replacement: Pair) {
            check(profile.value?.id == sourceId)
            profile.value = replacement
        }
    }
    private val calendar = emptyPreferenceEngineRepository<CalendarRepository>()
    private val wishes = emptyPreferenceEngineRepository<WishRepository>()
    private val gifts = emptyPreferenceEngineRepository<GiftRepository>()
    private val pokes = emptyPreferenceEngineRepository<PokeRepository>()
    private val quizzes = emptyPreferenceEngineRepository<QuizScoreRepository>()
    private val lessons = emptyPreferenceEngineRepository<LessonRepository>()
    private val tasks = emptyPreferenceEngineRepository<TaskRepository>()
    private val cycle = emptyPreferenceEngineRepository<CycleRepository>()
    private val diary = emptyPreferenceEngineRepository<DiaryRepository>()
    private val reminders = emptyPreferenceEngineRepository<DiaryReminderRepository>()
    private val status = SyncStatusHolder()
    private val api = SyncApi(settings)
    val pending = PendingChanges(settings, pairs, calendar, wishes, gifts, pokes, quizzes,
        lessons, tasks, cycle, diary, reminders, status, scope, preferencesRepository = preferences)
    val engine = SyncEngine(settings, api, pairs, calendar, wishes, gifts, pokes, quizzes,
        lessons, tasks, cycle, diary, reminders, status, preferencesRepository = preferences)
    val controller = SyncController(settings, api, engine, object : SyncScheduling {
        override fun schedulePeriodic() = Unit
        override fun cancelPeriodic() = Unit
        override fun syncNow() = Unit
    }, status, pending)

    suspend fun connect() {
        settings.setServerUrl("http://127.0.0.1:${server.port}")
        settings.saveCredentials(PREFERENCE_PAIR, "test-token", "ABCD")
    }

    fun reply(changes: ChangesDto): kotlin.Pair<Int, String> = 200 to
        """{"serverTime":${changes.serverTime},"changes":${json.encodeToString(ChangesDto.serializer(), changes)}}"""

    fun recreateEngine(): SyncEngine {
        val restored = SyncSettingsStore(dataStore, vault)
        return SyncEngine(restored, SyncApi(restored), pairs, calendar, wishes, gifts, pokes, quizzes,
            lessons, tasks, cycle, diary, reminders, status, preferencesRepository = preferences)
    }

    fun recreateController(): SyncController {
        val restored = SyncSettingsStore(dataStore, vault)
        val restoredApi = SyncApi(restored)
        val restoredEngine = SyncEngine(restored, restoredApi, pairs, calendar, wishes, gifts, pokes, quizzes,
            lessons, tasks, cycle, diary, reminders, status, preferencesRepository = preferences)
        return SyncController(restored, restoredApi, restoredEngine, object : SyncScheduling {
            override fun schedulePeriodic() = Unit
            override fun cancelPeriodic() = Unit
            override fun syncNow() = Unit
        }, status, pending)
    }

    override fun close() {
        scope.cancel()
        server.close()
    }
}

private data class PreferenceMerge(val items: List<PartnerPreferences>, val access: PreferenceAccess)
private data class PreferenceHttpRequest(val method: String, val path: String, val headers: Map<String, String>)

/** Без фильтрации и LWW. По умолчанию merge отклонён; тест явно сохраняет принятые строки. */
private class PreferenceRepositoryProbe(private val session: SyncPreferenceSession) : PartnerPreferencesRepository {
    private val rows = MutableStateFlow<List<PartnerPreferences>>(emptyList())
    val merges = mutableListOf<PreferenceMerge>()
    val detachedAccess = mutableListOf<PreferenceAccess>()
    val attachedPairs = mutableListOf<String>()
    var onMerge: ((List<PartnerPreferences>, PreferenceAccess) -> Unit)? = null
    var onDetach: (() -> Unit)? = null
    var onAttach: ((String) -> Unit)? = null

    fun replace(vararg items: PartnerPreferences) { rows.value = items.toList() }
    fun persistAccepted(items: List<PartnerPreferences>) {
        rows.value = (rows.value.associateBy { it.id } + items.associateBy { it.id }).values.toList()
    }
    override fun observeAllIncludingDeleted(): Flow<List<PartnerPreferences>> = rows
    override fun observe(): Flow<PreferenceCards> = error("Unexpected preference UI observation")
    override suspend fun saveOwn(fields: PreferenceFields, expectedOwnerDeviceId: String): PartnerPreferences =
        error("Sync must not edit the owner's card")
    override suspend fun mergeRemote(items: List<PartnerPreferences>, access: PreferenceAccess) {
        merges += PreferenceMerge(items.toList(), access)
        onMerge?.invoke(items, access)
    }
    override suspend fun attachOwn(pairId: String) {
        attachedPairs += pairId
        onAttach?.invoke(pairId)
    }
    override suspend fun detachPartner() {
        detachedAccess += session.current()
        onDetach?.invoke()
    }
}

private class PreferenceEngineDataStore(initialDeviceId: String) : DataStore<Preferences> {
    private val state = MutableStateFlow(if (initialDeviceId.isBlank()) emptyPreferences()
        else preferencesOf(stringPreferencesKey("local_device_id") to initialDeviceId))
    private val mutex = Mutex()
    override val data: Flow<Preferences> = state
    val snapshot: Preferences get() = state.value
    var rejectUpdate: ((Preferences, Preferences) -> Boolean)? = null

    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = mutex.withLock {
        val before = state.value
        val updated = transform(before)
        if (rejectUpdate?.invoke(before, updated) == true) throw IOException("DataStore commit failed")
        updated.also { state.value = it }
    }
}

private inline fun <reified T : Any> emptyPreferenceEngineRepository(): T = requireNotNull(T::class.java.cast(
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        if (method.returnType == Flow::class.java) flowOf(emptyList<Nothing>())
        else error("Unexpected repository call: ${method.name}")
    }
))

/** Реальные SyncEngine и Ktor-клиент; сеть ограничена loopback, Android API не нужны. */
private class PreferenceSyncHttpServer(
    private val respond: (String, String, Map<String, String>, String) -> kotlin.Pair<Int, String>
) : AutoCloseable {
    private val socket = ServerSocket().apply { bind(InetSocketAddress("127.0.0.1", 0)) }
    private val failure = AtomicReference<Throwable?>()
    val port: Int = socket.localPort
    private val worker = thread(isDaemon = true, name = "preference-sync-test") {
        try {
            while (!socket.isClosed) {
                socket.accept().use { client ->
                    client.soTimeout = 5_000
                    val input = client.getInputStream().buffered()
                    fun line(): String = buildString {
                        while (true) {
                            val byte = input.read()
                            if (byte < 0 || byte == 10) break
                            if (byte != 13) append(byte.toChar())
                        }
                    }
                    val request = line().split(' ')
                    var length = 0
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val header = line()
                        if (header.isEmpty()) break
                        headers[header.substringBefore(':').lowercase()] = header.substringAfter(':').trim()
                        if (header.startsWith("Content-Length:", ignoreCase = true)) {
                            length = header.substringAfter(':').trim().toInt()
                        }
                    }
                    val bytes = ByteArray(length)
                    var read = 0
                    while (read < length) {
                        val count = input.read(bytes, read, length - read)
                        check(count > 0) { "Incomplete HTTP request" }
                        read += count
                    }
                    val (status, response) = respond(request[0], request[1], headers, bytes.toString(Charsets.UTF_8))
                    val body = response.toByteArray(Charsets.UTF_8)
                    client.getOutputStream().use { output ->
                        output.write(("HTTP/1.1 $status Test\r\nContent-Type: application/json\r\n" +
                            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray())
                        output.write(body)
                    }
                }
            }
        } catch (closed: SocketException) {
            if (!socket.isClosed) failure.set(closed)
        } catch (error: Throwable) {
            failure.set(error)
        }
    }

    override fun close() {
        socket.close()
        worker.join(1_000)
        failure.get()?.let { throw AssertionError("Preference sync HTTP fixture failed", it) }
    }
}
