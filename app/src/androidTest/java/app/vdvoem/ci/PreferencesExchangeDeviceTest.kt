package app.vdvoem.ci

import android.content.Context
import android.content.ContextWrapper
import android.security.NetworkSecurityPolicy
import androidx.room.useReaderConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.vdvoem.core.data.LocalChangeSignal
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.db.createDatabase
import app.vdvoem.core.data.repository.RoomCalendarRepository
import app.vdvoem.core.data.repository.RoomCycleRepository
import app.vdvoem.core.data.repository.RoomDiaryReminderRepository
import app.vdvoem.core.data.repository.RoomDiaryRepository
import app.vdvoem.core.data.repository.RoomGiftRepository
import app.vdvoem.core.data.repository.RoomLessonRepository
import app.vdvoem.core.data.repository.RoomPairRepository
import app.vdvoem.core.data.repository.RoomPartnerPreferencesRepository
import app.vdvoem.core.data.repository.RoomPokeRepository
import app.vdvoem.core.data.repository.RoomQuizScoreRepository
import app.vdvoem.core.data.repository.RoomTaskRepository
import app.vdvoem.core.data.repository.RoomWishRepository
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.sync.ChangesDto
import app.vdvoem.core.sync.InMemoryTokenVault
import app.vdvoem.core.sync.PartnerPreferencesDto
import app.vdvoem.core.sync.PendingChanges
import app.vdvoem.core.sync.SyncApi
import app.vdvoem.core.sync.SyncController
import app.vdvoem.core.sync.SyncEngine
import app.vdvoem.core.sync.SyncException
import app.vdvoem.core.sync.SyncPreferenceSession
import app.vdvoem.core.sync.SyncResult
import app.vdvoem.core.sync.SyncScheduling
import app.vdvoem.core.sync.SyncSettingsStore
import app.vdvoem.core.sync.SyncStatusHolder
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Two synthetic Android Room + DataStore clients against an explicitly supplied disposable backend. */
@RunWith(AndroidJUnit4::class)
class PreferencesExchangeDeviceTest {
    @Test
    fun twoIsolatedClientsExchangeClearReopenRejectForeignOwnerAndLeaveForAnotherPair() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue("Requires the explicit disposable backend invocation", arguments.containsKey(SERVER_ARGUMENT))
        require(arguments.getString(SERVER_ARGUMENT) == ENDPOINT) {
            "Only the exact disposable loopback endpoint is allowed"
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("Use the isolated QA package", "app.vdvoem.kmpqa", context.packageName)
        assertTrue("The QA debug network policy must permit loopback HTTP",
            NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("127.0.0.1"))
        val root = File(context.cacheDir, "preferences-exchange-${UUID.randomUUID()}")
        check(root.mkdir())
        var first: ExchangeClient? = null
        var second: ExchangeClient? = null
        var result = "FAIL"
        try {
            // The instrumentation target has its own Application listeners. Synthetic writes
            // must not schedule work against that Application's normal database or credentials.
            withTimeout(180_000L) { LocalChangeSignal.muted {
                val contextA = IsolatedClientContext(context, child(root, "a"))
                val contextB = IsolatedClientContext(context, child(root, "b"))
                assertSame(contextA, contextA.applicationContext)
                assertSame(contextB, contextB.applicationContext)
                assertNotEquals(contextA.filesDir.canonicalPath, contextB.filesDir.canonicalPath)
                assertNotEquals(contextA.getDatabasePath(VdvoemDatabase.NAME).canonicalPath,
                    contextB.getDatabasePath(VdvoemDatabase.NAME).canonicalPath)
                assertNotEquals(context.getDatabasePath(VdvoemDatabase.NAME).canonicalPath,
                    contextA.getDatabasePath(VdvoemDatabase.NAME).canonicalPath)
                assertNotEquals(context.filesDir.canonicalPath, contextA.filesDir.canonicalPath)
                // Retain the same vault across repository/store reconstruction, as a platform vault would.
                val vaultA = InMemoryTokenVault()
                val vaultB = InMemoryTokenVault()
                first = ExchangeClient(contextA, vaultA)
                second = ExchangeClient(contextB, vaultB)
                var alice = checkNotNull(first)
                val bob = checkNotNull(second)
                alice.assertIsolatedFile()
                bob.assertIsolatedFile()
                assertFalse(alice.settings.current().isConfigured)
                assertFalse(bob.settings.current().isConfigured)
                val ownerA = alice.settings.deviceId()
                val ownerB = bob.settings.deviceId()
                assertUuid(ownerA)
                assertUuid(ownerB)
                assertNotEquals(ownerA, ownerB)
                val localA = alice.preferences.saveOwn(FIELDS_A, ownerA)
                val localB = bob.preferences.saveOwn(FIELDS_B, ownerB)
                assertNotEquals(localA.pairId, localB.pairId)
                alice.controller.setServerUrl(ENDPOINT)
                bob.controller.setServerUrl(ENDPOINT)
                success(alice.controller.createPair("Preferences QA A", "Preferences QA B"), "create pair")
                val pairA = alice.settings.current().pairId
                val invite = alice.settings.current().inviteCode
                assertUuid(pairA)
                assertTrue(invite.isNotBlank())
                val attachedA = alice.preferences.observe().first().own!!
                assertNotEquals(localA.id, attachedA.id)
                assertEquals(pairA, attachedA.pairId)
                assertEquals(FIELDS_A, attachedA.fields)
                success(bob.controller.joinPair(invite), "join pair")
                assertEquals(pairA, bob.settings.current().pairId)
                val attachedB = bob.preferences.observe().first().own!!
                assertNotEquals(localB.id, attachedB.id)
                assertEquals(pairA, attachedB.pairId)
                assertEquals(FIELDS_B, attachedB.fields)
                success(alice.engine.syncOnce(), "pull partner B")
                success(bob.engine.syncOnce(), "pull partner A")
                assertEquals(attachedB, alice.preferences.observe().first().partner)
                assertEquals(attachedA, bob.preferences.observe().first().partner)
                val published = alice.api.pull(0).partnerPreferences
                assertEquals(setOf(ownerA, ownerB), published.map { it.ownerDeviceId }.toSet())
                assertEquals(FIELDS_A, published.single { it.ownerDeviceId == ownerA }.fields())
                assertEquals(FIELDS_B, published.single { it.ownerDeviceId == ownerB }.fields())

                // Offline here means no network/sync invocation for this client; device connectivity is untouched.
                val offlineFields = FIELDS_A.copy(
                    treats = "Черника", dislikedTreats = "  Изюм\nКурага  ", note = "Офлайн; после повторного открытия ♥\n"
                )
                val offline = alice.preferences.saveOwn(offlineFields, ownerA)
                assertEquals(attachedA.id, offline.id)
                assertTrue(offline.version > attachedA.version)
                assertEquals(attachedA, bob.preferences.observe().first().partner)
                assertEquals(FIELDS_A, bob.api.pull(0).partnerPreferences.single { it.ownerDeviceId == ownerA }.fields())
                val independentB = bob.preferences.saveOwn(FIELDS_B.copy(dislikedFlowers = "Тюльпаны 🌷\nМаки"), ownerB)
                assertEquals(1, bob.controller.refreshPending())
                alice.close()
                first = null
                first = ExchangeClient(contextA, vaultA)
                alice = checkNotNull(first)
                alice.assertIsolatedFile()
                assertEquals(ownerA, alice.settings.deviceId())
                assertEquals(pairA, alice.settings.current().pairId)
                assertEquals(offline, alice.preferences.observe().first().own)
                assertEquals(attachedB, alice.preferences.observe().first().partner)
                assertEquals(1, alice.controller.refreshPending())
                success(alice.engine.syncOnce(), "publish reopened offline edit")
                success(bob.engine.syncOnce(), "receive A and publish B's independent edit")
                success(alice.engine.syncOnce(), "receive B's independent edit")
                assertEquals(offline, bob.preferences.observe().first().partner)
                assertEquals(independentB, bob.preferences.observe().first().own)
                assertEquals(offline, alice.preferences.observe().first().own)
                assertEquals(independentB, alice.preferences.observe().first().partner)
                assertEquals(0, alice.controller.refreshPending())
                assertEquals(0, bob.controller.refreshPending())

                exchangeIndependentChanges(alice, bob, clothing = "S / 36", shoes = "  EU 38½  ")
                val updatedB = exchangeIndependentChanges(bob, alice, clothing = "XL", shoes = "UK 9")

                val cleared = alice.preferences.saveOwn(PreferenceFields(), ownerA)
                success(alice.engine.syncOnce(), "publish explicit empty fields")
                success(bob.engine.syncOnce(), "receive explicit empty fields")
                assertEquals(PreferenceFields(), bob.preferences.observe().first().partner!!.fields)
                assertEquals(PreferenceFields(), bob.api.pull(0).partnerPreferences.single { it.ownerDeviceId == ownerA }.fields())
                assertEquals(updatedB, bob.preferences.observe().first().own)
                var ownerRejected = false
                try {
                    alice.preferences.saveOwn(FIELDS_A, ownerB)
                } catch (_: IllegalStateException) {
                    ownerRejected = true
                }
                assertTrue("A foreign owner cannot edit through the Room repository", ownerRejected)
                val forged = PartnerPreferencesDto(
                    id = cleared.id, pairId = pairA, ownerDeviceId = ownerA,
                    dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = "",
                    shoeSize = "", note = "forged synthetic payload", updatedAt = cleared.updatedAt + 1,
                    version = cleared.version + 1
                )
                expectStatus(400) { bob.api.push(ChangesDto(partnerPreferences = listOf(forged))) }
                assertEquals(PreferenceFields(), alice.api.pull(0).partnerPreferences.single { it.ownerDeviceId == ownerA }.fields())
                assertEquals(cleared, alice.preferences.observe().first().own)

                val revokedSnapshot = alice.settings.current()
                alice.controller.leavePair()
                assertFalse(alice.settings.current().isConfigured)
                assertEquals(ownerA, alice.settings.deviceId())
                val detached = alice.preferences.observe().first().own!!
                assertNotEquals(cleared.id, detached.id)
                assertNotEquals(pairA, detached.pairId)
                assertEquals(cleared.version + 1, detached.version)
                assertEquals(PreferenceFields(), detached.fields)
                assertNull(alice.preferences.observe().first().partner)
                assertEquals(listOf(ownerA), alice.database.partnerPreferencesDao().allPreferencesIncludingDeleted().map { it.ownerDeviceId })
                expectStatus(401) { alice.api.pull(0, revokedSnapshot) }
                success(bob.engine.syncOnce(), "receive partner leave tombstone")
                assertNull("The former partner is hidden after the leave tombstone", bob.preferences.observe().first().partner)
                assertEquals(updatedB, bob.preferences.observe().first().own)
                val firstTombstone = bob.preferences.observeAllIncludingDeleted().first().single { it.ownerDeviceId == ownerA }
                assertEquals(cleared.id, firstTombstone.id)
                assertEquals(PreferenceFields(), firstTombstone.fields)
                assertTrue("Leave must deliver a tombstone to the remaining partner", firstTombstone.deletedAt != null)
                assertTrue(firstTombstone.version > cleared.version)

                success(alice.controller.joinPair(invite), "rejoin the same pair")
                success(alice.engine.syncOnce(), "confirm canonical own card after rejoin")
                success(bob.engine.syncOnce(), "receive revived empty partner card")
                assertEquals(pairA, alice.settings.current().pairId)
                assertEquals(ownerA, alice.settings.deviceId())
                val revived = alice.preferences.observe().first().own!!
                assertEquals("Rejoin must adopt the original server primary key", cleared.id, revived.id)
                assertNotEquals(detached.id, revived.id)
                assertEquals(pairA, revived.pairId)
                assertEquals(ownerA, revived.ownerDeviceId)
                assertEquals("Explicitly cleared fields must stay empty after rejoin", PreferenceFields(), revived.fields)
                assertNull("The own card must be live after rejoin", revived.deletedAt)
                assertTrue(revived.version > firstTombstone.version)
                assertEquals(updatedB, alice.preferences.observe().first().partner)
                assertEquals("The remaining partner must see the revived canonical card", revived,
                    bob.preferences.observe().first().partner)
                assertEquals(updatedB, bob.preferences.observe().first().own)
                assertEquals("The canonical response must acknowledge the cleared card", 0, alice.controller.refreshPending())
                assertEquals("The temporary local UUID must not leave a duplicate own card", listOf(cleared.id),
                    alice.database.partnerPreferencesDao().allPreferencesIncludingDeleted()
                        .filter { it.ownerDeviceId == ownerA }.map { it.id })
                val serverRevived = alice.api.pull(0).partnerPreferences.single { it.ownerDeviceId == ownerA }
                assertEquals(cleared.id, serverRevived.id)
                assertEquals(PreferenceFields(), serverRevived.fields())
                assertNull(serverRevived.deletedAt)
                assertEquals(revived.version, serverRevived.version)

                // The second leave must erase actual content on the server and keep the author's local draft.
                val refilled = alice.preferences.saveOwn(offlineFields, ownerA)
                success(alice.engine.syncOnce(), "publish non-empty card before second leave")
                success(bob.engine.syncOnce(), "receive non-empty card before second leave")
                assertEquals(refilled, bob.preferences.observe().first().partner)
                alice.controller.leavePair()
                assertFalse(alice.settings.current().isConfigured)
                val detachedAgain = alice.preferences.observe().first().own!!
                assertNotEquals(revived.id, detachedAgain.id)
                assertNotEquals(detached.id, detachedAgain.id)
                assertNotEquals(pairA, detachedAgain.pairId)
                assertEquals(ownerA, detachedAgain.ownerDeviceId)
                assertEquals(refilled.fields, detachedAgain.fields)
                assertTrue(detachedAgain.version > refilled.version)
                assertNull(alice.preferences.observe().first().partner)
                assertEquals(listOf(ownerA), alice.database.partnerPreferencesDao().allPreferencesIncludingDeleted().map { it.ownerDeviceId })
                success(bob.engine.syncOnce(), "receive leave tombstone after rejoin")
                assertNull("Leaving again must hide the revived partner card", bob.preferences.observe().first().partner)
                assertEquals(updatedB, bob.preferences.observe().first().own)
                val secondTombstone = bob.preferences.observeAllIncludingDeleted().first().single { it.ownerDeviceId == ownerA }
                assertEquals(cleared.id, secondTombstone.id)
                assertEquals(PreferenceFields(), secondTombstone.fields)
                assertTrue("The second leave must deliver a new tombstone", secondTombstone.deletedAt != null)
                assertTrue(secondTombstone.version > refilled.version)
                val serverDeleted = bob.api.pull(0).partnerPreferences.single { it.ownerDeviceId == ownerA }
                assertEquals(PreferenceFields(), serverDeleted.fields())
                assertEquals(secondTombstone.deletedAt, serverDeleted.deletedAt)

                success(alice.controller.createPair("Preferences QA new A", "Preferences QA new C"), "create another pair")
                val nextPair = alice.settings.current().pairId
                assertUuid(nextPair)
                assertNotEquals(pairA, nextPair)
                val nextOwn = alice.preferences.observe().first().own!!
                assertNotEquals(cleared.id, nextOwn.id)
                assertNotEquals(detached.id, nextOwn.id)
                assertNotEquals(detachedAgain.id, nextOwn.id)
                assertEquals(ownerA, nextOwn.ownerDeviceId)
                assertEquals(nextPair, nextOwn.pairId)
                assertEquals(refilled.fields, nextOwn.fields)
                assertTrue(nextOwn.version > detachedAgain.version)
                assertNull(alice.preferences.observe().first().partner)
                val publishedInNewPair = alice.api.pull(0).partnerPreferences.single()
                assertEquals(ownerA, publishedInNewPair.ownerDeviceId)
                assertEquals(refilled.fields, publishedInNewPair.fields())
                assertEquals(listOf(ownerA), alice.database.partnerPreferencesDao().allPreferencesIncludingDeleted().map { it.ownerDeviceId })
                assertEquals(pairA, bob.settings.current().pairId)
                assertEquals(updatedB, bob.preferences.observe().first().own)
                result = "PASS"
            } }
        } finally {
            // Only synthetic credentials and this invocation's new UUID directory are cleaned up.
            try {
                withContext(NonCancellable) { LocalChangeSignal.muted {
                    try {
                        first?.let { client ->
                            try { withTimeout(25_000L) { client.revokeIfConfigured() } } finally { client.close() }
                        }
                    } finally {
                        second?.let { client ->
                            try { withTimeout(25_000L) { client.revokeIfConfigured() } } finally { client.close() }
                        }
                    }
                } }
            } finally {
                try {
                    check(root.deleteRecursively()) { "Could not remove this invocation's isolated cache files" }
                } finally {
                    val evidence = File(context.getExternalFilesDir(null), "preferences-exchange-qa").apply { mkdirs() }
                    File(evidence, "report.txt").writeText(
                        "PreferencesExchangeDeviceTest: $result\n" +
                            "Endpoint: $ENDPOINT\n" +
                            "Clients: two isolated cache Room/DataStore instances and in-memory vaults\n" +
                            "Coverage: Room v17, ten fields, independent sizes, likes and dislikes edited and cleared both ways, outbox, offline edit/reopen, explicit clear, foreign-owner HTTP 400, revoked-token HTTP 401, leave tombstone, same-pair rejoin with canonical UUID and empty card, second leave/cache cleanup, new pair\n" +
                            "Normal application database, settings and credentials were not selected by this test.\n"
                    )
                }
            }
        }
    }

    private suspend fun exchangeIndependentChanges(
        sender: ExchangeClient, receiver: ExchangeClient, clothing: String, shoes: String
    ): PartnerPreferences {
        var previous = checkNotNull(sender.preferences.observe().first().own)
        val other = checkNotNull(receiver.preferences.observe().first().own)
        val original = previous.fields
        suspend fun change(name: String, replacement: String, edit: PreferenceFields.(String) -> PreferenceFields) {
            for (value in listOf("", replacement)) {
                val fields = previous.fields.edit(value)
                assertNotEquals(name, previous.fields, fields)
                val saved = sender.preferences.saveOwn(fields, previous.ownerDeviceId)
                assertEquals(previous.id, saved.id)
                assertTrue(saved.version > previous.version && saved.updatedAt > previous.updatedAt)
                assertEquals(fields, saved.fields)
                assertEquals(saved, sender.preferences.observe().first().own)
                assertEquals(previous, receiver.preferences.observe().first().partner)
                assertEquals(1, sender.controller.refreshPending())
                success(sender.engine.syncOnce(), "publish $name")
                assertEquals(0, sender.controller.refreshPending())
                success(receiver.engine.syncOnce(), "receive $name")
                val received = receiver.preferences.observe().first()
                assertEquals(name, saved, received.partner)
                assertEquals(other, received.own)
                assertEquals(0, receiver.controller.refreshPending())
                val published = receiver.api.pull(0).partnerPreferences.single { it.ownerDeviceId == saved.ownerDeviceId }
                assertEquals(name, fields, published.fields())
                previous = saved
            }
        }
        change("clothingSize", clothing) { copy(clothingSize = it) }
        change("shoeSize", shoes) { copy(shoeSize = it) }
        change("treats", "${original.treats}\nМанго") { copy(treats = it) }
        change("dislikedTreats", "${original.dislikedTreats}\nЗефир") { copy(dislikedTreats = it) }
        change("flowers", "${original.flowers}, ирисы") { copy(flowers = it) }
        change("dislikedFlowers", "${original.dislikedFlowers}, гвоздики") { copy(dislikedFlowers = it) }
        change("fragrances", "${original.fragrances}, бергамот") { copy(fragrances = it) }
        change("dislikedFragrances", "${original.dislikedFragrances}, мята") { copy(dislikedFragrances = it) }
        return previous
    }

    private class ExchangeClient(private val context: Context, vault: InMemoryTokenVault) {
        val database = createDatabase(context)
        val settings = SyncSettingsStore(context, vault)
        val api = SyncApi(settings)
        val preferences = RoomPartnerPreferencesRepository(database, SyncPreferenceSession(settings))
        private val pair = RoomPairRepository(database.pairDao())
        private val calendar = RoomCalendarRepository(database.eventDao())
        private val wishes = RoomWishRepository(database.wishDao())
        private val gifts = RoomGiftRepository(database.giftDao())
        private val pokes = RoomPokeRepository(database.pokeDao())
        private val scores = RoomQuizScoreRepository(database.quizScoreDao())
        private val lessons = RoomLessonRepository(database.lessonDao())
        private val tasks = RoomTaskRepository(database.taskDao())
        private val cycle = RoomCycleRepository(database.cycleDayDao(), database.cycleSettingsDao(),
            database.cyclePeriodDao(), database.cycleForecastSettingsDao())
        private val diary = RoomDiaryRepository(database.diaryDao())
        private val reminders = RoomDiaryReminderRepository(database.diaryReminderDao())
        private val status = SyncStatusHolder()
        private val backgroundJob = SupervisorJob()
        private val scope = CoroutineScope(backgroundJob + Dispatchers.Default)
        val engine = SyncEngine(settings, api, pair, calendar, wishes, gifts, pokes, scores,
            lessons, tasks, cycle, diary, reminders, status, preferencesRepository = preferences)
        private val pending = PendingChanges(settings, pair, calendar, wishes, gifts, pokes, scores,
            lessons, tasks, cycle, diary, reminders, status, scope, preferencesRepository = preferences)
        val controller = SyncController(settings, api, engine, NoScheduling, status, pending)

        suspend fun assertIsolatedFile() {
            database.useReaderConnection { connection ->
                connection.usePrepared("PRAGMA database_list") { rows ->
                    var count = 0
                    while (rows.step()) if (rows.getText(1) == "main") {
                        assertEquals(context.getDatabasePath(VdvoemDatabase.NAME).canonicalPath,
                            File(rows.getText(2)).canonicalPath)
                        count++
                    }
                    assertEquals(1, count)
                }
                connection.usePrepared("PRAGMA user_version") { rows ->
                    assertTrue(rows.step())
                    assertEquals(17L, rows.getLong(0))
                }
            }
        }

        suspend fun revokeIfConfigured() {
            if (settings.current().isConfigured) {
                check(settings.current().baseUrl == ENDPOINT)
                controller.leavePair()
            }
        }

        suspend fun close() {
            backgroundJob.cancelAndJoin()
            engine.awaitIdle()
            database.close()
        }
    }

    private object NoScheduling : SyncScheduling {
        override fun schedulePeriodic() = Unit
        override fun cancelPeriodic() = Unit
        override fun syncNow() = Unit
    }

    private class IsolatedClientContext(base: Context, root: File) : ContextWrapper(base) {
        private val testRoot = root.canonicalFile
        private val databaseFile = File(child(testRoot, "databases"), VdvoemDatabase.NAME)
        private val testFiles = child(testRoot, "files")
        private val testCache = child(testRoot, "cache")
        private val testNoBackup = child(testRoot, "no_backup")
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = testFiles
        override fun getCacheDir(): File = testCache
        override fun getNoBackupFilesDir(): File = testNoBackup
        override fun getDataDir(): File = testRoot
        override fun getDatabasePath(name: String): File {
            check(name == VdvoemDatabase.NAME ||
                (File(name).isAbsolute && File(name).canonicalFile == databaseFile.canonicalFile))
            return databaseFile
        }
    }

    private fun success(result: SyncResult, phase: String) {
        if (result !is SyncResult.Success) {
            val status = ((result as? SyncResult.Error)?.cause as? SyncException)?.statusCode
            throw AssertionError("Synthetic exchange phase '$phase' failed (HTTP $status)")
        }
    }

    private suspend fun expectStatus(status: Int, action: suspend () -> Unit) {
        var actual: Int? = null
        try { action() } catch (error: SyncException) { actual = error.statusCode }
        assertEquals("Disposable backend authorization response", status, actual)
    }

    private fun PartnerPreferencesDto.fields() = PreferenceFields(
        clothingSize = sizes, shoeSize = checkNotNull(shoeSize) { "Expected an explicit shoeSize string" },
        dislikedTreats = checkNotNull(dislikedTreats) { "Expected an explicit dislikedTreats string" },
        dislikedFlowers = checkNotNull(dislikedFlowers) { "Expected an explicit dislikedFlowers string" },
        dislikedFragrances = checkNotNull(dislikedFragrances) { "Expected an explicit dislikedFragrances string" },
        treats = treats, flowers = flowers, fragrances = fragrances, avoid = avoid, note = note
    )

    private fun assertUuid(value: String) {
        assertEquals(value.lowercase(), UUID.fromString(value).toString())
    }

    private companion object {
        const val SERVER_ARGUMENT = "preferencesQaServerUrl"
        const val ENDPOINT = "http://127.0.0.1:18091"
        fun child(root: File, name: String): File = File(root, name).apply { check(mkdir()) }
        val FIELDS_A = PreferenceFields(
            "M / 38", "Шоколад; O'Reilly", "Пионы 🌸", "Цитрус", "Лилии", "Карточка A\n♥", shoeSize = "EU 39",
            dislikedTreats = "Мёд", dislikedFlowers = "Маки", dislikedFragrances = "  Ваниль  "
        )
        val FIELDS_B = PreferenceFields(
            "L / 42", "Какао", "Розы 🌹", "Древесный", "Орехи", "Карточка B\n♥", shoeSize = "43 EU",
            dislikedTreats = "Карамель", dislikedFlowers = "Тюльпаны 🌷", dislikedFragrances = "Мускус\nКорица"
        )
    }
}
