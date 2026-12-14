package app.vdvoem.ci

import android.content.Context
import android.content.ContextWrapper
import android.app.Notification
import android.app.NotificationManager
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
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
import app.vdvoem.core.data.repository.RoomPairEntryRepository
import app.vdvoem.core.data.repository.RoomPartnerPreferencesRepository
import app.vdvoem.core.data.repository.RoomPokeRepository
import app.vdvoem.core.data.repository.RoomQuizScoreRepository
import app.vdvoem.core.data.repository.RoomTaskRepository
import app.vdvoem.core.data.repository.RoomWishRepository
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishExperience
import app.vdvoem.core.domain.model.WishStep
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
import app.vdvoem.feature.quizzes.*
import app.vdvoem.notify.QuizNotifier
import kotlinx.coroutines.delay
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
                val moodId = UUID.randomUUID().toString()
                val homeworkId = UUID.randomUUID().toString()
                val access = alice.entries.observe("mood").first().access
                val mood = """{"date":"2026-12-13","mood":"GOOD","comment":"Tea together?"}"""
                val photo = assignmentWithJpegs()
                assertTrue(alice.entries.save("mood", moodId, mood, true, access))
                assertTrue(alice.entries.save("homework", homeworkId, photo, false, access))
                assertTrue(alice.entries.save("drawingDraft", UUID.randomUUID().toString(), INK, false, access))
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
                assertEquals(photo, alice.entries.observe("homework").first().entries.single().payload)
                assertEquals(mood, alice.entries.observe("mood").first().entries.single().payload)
                assertEquals(INK, alice.entries.observe("drawingDraft").first().entries.single().payload)
                assertEquals(attachedB, alice.preferences.observe().first().partner)
                assertEquals(2, alice.controller.refreshPending())
                success(alice.engine.syncOnce(), "publish reopened offline edit")
                success(bob.engine.syncOnce(), "receive A and publish B's independent edit")
                success(alice.engine.syncOnce(), "receive B's independent edit")
                assertEquals(offline, bob.preferences.observe().first().partner)
                assertEquals(independentB, bob.preferences.observe().first().own)
                assertEquals(offline, alice.preferences.observe().first().own)
                assertEquals(independentB, alice.preferences.observe().first().partner)
                assertEquals(0, alice.controller.refreshPending())
                assertEquals(0, bob.controller.refreshPending())

                val supportId = exchangeMoodsAndGuides(alice, bob, moodId, mood)
                exchangeQuizzes(alice, bob)
                exchangeInteractions(alice, bob)
                exchangeHomework(alice, bob, homeworkId, photo)
                exchangeGamePlansAndWishes(alice, bob)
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
                assertTrue(alice.entries.observe("drawing", "drawingHidden", "packing", "packed", "bingo", "bingoCell").first().entries.isEmpty())
                assertTrue(alice.entries.observe("plan", "topic", "round", "answer", "quizStart", "quizSheet", "quizDraft").first().entries.isEmpty())
                assertFalse(alice.entries.observe("support").first().entries.single().shared)
                assertFalse(alice.entries.save("support", supportId, "{}", true, access))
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
                assertTrue(bob.entries.observe("round", "answer", "quizStart", "quizSheet", "quizDraft").first().entries.isEmpty())
                assertTrue(bob.entries.observe("drawing", "packing", "packed", "bingo", "bingoCell").first().entries.isEmpty())
                val remaining = bob.entries.observe("mood", "support").first().entries
                assertEquals(2, remaining.size)
                assertTrue(remaining.all { it.ownerDeviceId == ownerB })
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
                assertTrue(alice.api.pull(0).pairEntries.isEmpty())
                assertTrue(alice.api.pull(0).wishes.isEmpty())
                assertTrue(alice.entries.observe("plan", "topic", "round", "answer").first().entries.isEmpty())
                assertEquals(2, alice.entries.observe("mood", "support").first().entries.count { !it.shared })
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
                            "Coverage: Room v18, preferences, mood, support, shared JPEG assignments, hidden answers, dates, study plans, wish experiences and steps, offline edit/reopen, revocation, leave, rejoin and new pair\n" +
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

    private suspend fun exchangeInteractions(alice: ExchangeClient, bob: ExchangeClient) {
        fun id() = UUID.randomUUID().toString()
        val a = alice.entries.observe("need").first().access
        val b = bob.entries.observe("need").first().access
        val request = id()
        val board = id()
        val drawing = id()
        val item = id()
        val note = """{"choice":"HUG","note":""}"""
        assertTrue(alice.entries.save("need", request, note, true, a))
        assertTrue(alice.entries.save("drawing", drawing, INK, true, a))
        assertTrue(alice.entries.save("packing", item, """{"title":"Book","date":"2026-12-15","assignment":"BOTH"}""", true, a))
        assertTrue(alice.entries.save("bingo", board,
            """{"month":"2026-12","size":3,"tasks":["A","B","C","D","E","F","G","H","I"]}""", true, a))
        success(alice.engine.syncOnce(), "publish interactions")
        success(bob.engine.syncOnce(), "receive interactions")
        assertEquals(listOf(request), bob.needs)
        assertFalse(bob.entries.save("need", request, note, true, b))
        assertTrue(bob.entries.save("needAck", id(), """{"version":1}""", true, b, request))
        val incoming = bob.entries.observe("drawing", "drawingHidden", "drawingDraft").first()
        assertEquals(1, incoming.entries.size)
        assertEquals(INK, app.vdvoem.widget.drawing.receivedDrawing(incoming))
        val stamp = incoming.entries.single().updatedAt
        assertTrue(bob.entries.save("drawingHidden", id(), """{"id":"$drawing","version":1,"updatedAt":$stamp}""", false, b))
        assertNull(app.vdvoem.widget.drawing.receivedDrawing(bob.entries.observe("drawing", "drawingHidden").first()))
        listOf(alice, bob).forEachIndexed { index, client ->
            val access = if (index == 0) a else b
            assertTrue(client.entries.save("packed", id(), """{"packed":true}""", true, access, item))
            assertTrue(client.entries.save("bingoCell", id(), """{"index":$index,"text":"T$index","done":true}""", true, access, board))
        }
        success(bob.engine.syncOnce(), "partner offline edits")
        success(alice.engine.syncOnce(), "merge marks")
        assertEquals(request, alice.entries.observe("needAck").first().entries.single().parentId)
        assertTrue(alice.entries.remove(request, a))
        val changed = INK.replace("ABABAAAA", "ABABBBBB")
        assertTrue(alice.entries.save("drawing", drawing, changed, true, a))
        success(alice.engine.syncOnce(), "complete request and replace drawing")
        success(bob.engine.syncOnce(), "observe new drawing")
        assertEquals(changed, app.vdvoem.widget.drawing.receivedDrawing(bob.entries.observe("drawing", "drawingHidden").first()))
        assertTrue(bob.entries.observe("need", "needAck").first().entries.isEmpty())
        assertTrue(bob.api.pull(0).pairEntries.none { it.kind in setOf("drawingDraft", "drawingHidden") })
        for (client in listOf(alice, bob)) {
            assertEquals(2, client.entries.observe("bingoCell").first().entries.size)
            assertEquals(2, client.entries.observe("packed").first().entries.size)
        }
    }

    private suspend fun exchangeMoodsAndGuides(
        alice: ExchangeClient, bob: ExchangeClient, moodId: String, mood: String
    ): String {
        fun id() = UUID.randomUUID().toString()
        val a = alice.entries.observe("mood").first().access
        val b = bob.entries.observe("mood").first().access
        assertEquals(mood, bob.entries.observe("mood").first().entries.single().payload)
        val supportId = UUID.randomUUID().toString()
        val guide = """{"answers":{"SAD":"Listen"}}"""
        val otherMood = """{"date":"2026-12-13","mood":"GREAT","comment":"Yes!"}"""
        val otherGuide = """{"answers":{"SAD":"Hug me"}}"""
        assertTrue(alice.entries.save("support", supportId, guide, true, a))
        assertTrue(bob.entries.save("mood", id(), otherMood, true, b))
        assertTrue(bob.entries.save("support", id(), otherGuide, true, b))
        success(alice.engine.syncOnce(), "publish guide")
        success(bob.engine.syncOnce(), "exchange both guides and moods")
        success(alice.engine.syncOnce(), "receive partner mood and guide")
        for (client in listOf(alice, bob)) {
            val feed = client.entries.observe("mood", "support").first()
            assertEquals(4, feed.entries.size)
            assertTrue(feed.entries.all { it.shared && it.pairId == a.pairId })
            assertEquals(mapOf(a.ownerDeviceId to setOf(mood, guide), b.ownerDeviceId to setOf(otherMood, otherGuide)),
                feed.entries.groupBy { it.ownerDeviceId }.mapValues { (_, rows) -> rows.map { it.payload }.toSet() })
            for (entry in feed.entries.filter { it.ownerDeviceId != feed.access.ownerDeviceId }) {
                assertFalse(client.entries.save(entry.kind, entry.id, "{}", true, feed.access))
                assertFalse(client.entries.remove(entry.id, feed.access))
            }
        }
        val changed = mood.replace("Tea", "Coffee")
        assertTrue(alice.entries.save("mood", moodId, changed, true, a))
        success(alice.engine.syncOnce(), "edit own mood")
        success(bob.engine.syncOnce(), "receive updated comment")
        val moods = bob.entries.observe("mood").first().entries
        assertEquals(2, moods.size)
        assertEquals(changed, moods.single { it.id == moodId }.payload)
        return supportId
    }

    private suspend fun exchangeHomework(alice: ExchangeClient, bob: ExchangeClient, homeworkId: String, photo: String) {
        val access = alice.entries.observe("homework").first().access
        assertTrue(bob.api.pull(0).pairEntries.none { it.kind == "homework" })
        val secondTask = UUID.randomUUID().toString()
        assertTrue(alice.entries.save("homework", homeworkId, photo, true, access))
        assertTrue(alice.entries.save("homework", secondTask, photo, true, access))
        success(alice.engine.syncOnce(), "publish two independent photo batches")
        success(bob.engine.syncOnce(), "receive shared tasks")
        val bAccess = bob.entries.observe("homework").first().access
        val received = bob.entries.observe("homework").first().entries
        assertEquals(2, received.size)
        assertTrue(received.all { it.payload == photo })
        val image = org.json.JSONObject(received.first().payload).getJSONArray("photos").getString(0)
        val bytes = android.util.Base64.decode(image, android.util.Base64.DEFAULT)
        val decoded = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertEquals(512, decoded.width)
        decoded.recycle()
        assertTrue(bob.entries.save("homeworkStatus", UUID.randomUUID().toString(), """{"status":"DONE"}""", true, bAccess, homeworkId))
        success(bob.engine.syncOnce(), "publish independent status")
        success(alice.engine.syncOnce(), "receive status")
        assertEquals(bAccess.ownerDeviceId, alice.entries.observe("homeworkStatus").first().entries.single().ownerDeviceId)
        assertTrue(alice.entries.save("homework", homeworkId, photo, false, access))
        assertTrue(alice.entries.remove(secondTask, access))
        success(alice.engine.syncOnce(), "revoke and delete")
        success(bob.engine.syncOnce(), "purge cached records")
        assertTrue(bob.entries.observe("homework", "homeworkStatus").first().entries.isEmpty())
        assertTrue(bob.api.pull(0).pairEntries.filter { it.kind.startsWith("homework") }.all { it.payload.isEmpty() })
        assertEquals(photo, alice.entries.observe("homework").first().entries.single().payload)
        assertEquals(0, alice.controller.refreshPending())
    }

    private fun assignmentWithJpegs(): String {
        val bitmap = android.graphics.Bitmap.createBitmap(512, 512, android.graphics.Bitmap.Config.ARGB_8888)
        val random = kotlin.random.Random(42)
        val pixels = IntArray(512 * 512) { random.nextInt() or android.graphics.Color.BLACK }
        bitmap.setPixels(pixels, 0, 512, 0, 0, 512, 512)
        val stream = java.io.ByteArrayOutputStream()
        check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, stream))
        bitmap.recycle()
        val image = android.util.Base64.encodeToString(stream.toByteArray(), android.util.Base64.NO_WRAP)
        val payload = """{"subject":"Math","text":"Read","dueDate":"2026-12-15","photos":["$image","$image","$image","$image"]}"""
        check(payload.length in 1_000_000..1_500_000)
        return payload
    }

    private suspend fun exchangeQuizzes(alice: ExchangeClient, bob: ExchangeClient) {
        val quiz = QuizCatalog.quizzes.first()
        val manager = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(NotificationManager::class.java)
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        suspend fun open(client: ExchangeClient) = withContext(Dispatchers.Main) {
            val provider = ViewModelProvider(owner, viewModelFactory { initializer { client.quizzes() } })
            provider[client.settings.deviceId(), QuizzesViewModel::class.java]
        }
        suspend fun QuizzesViewModel.await(condition: (QuizzesUiState) -> Boolean) = withTimeout(8_000) {
            state.first { check(!it.failed); it.ready && !it.saving && condition(it) }
        }
        suspend fun QuizzesViewModel.complete(from: Int, choice: Int) {
            for (index in from..quiz.questions.lastIndex) {
                await { it.questionIndex == index && it.outcome == null && !it.waiting }
                selectOption(choice)
                await { it.answers[index] == choice }
                next()
            }
            await { it.waiting && it.outcome == null }
        }
        try {
            val a = open(alice)
            a.await { it.connected }
            a.start(quiz.id)
            a.await { it.activeQuiz == quiz }
            a.selectOption(0)
            a.await { it.answers[0] == 0 }
            a.next()
            a.await { it.questionIndex == 1 }
            val pending = alice.entries.pending(alice.entries.observe("quizStart").first().access)
            assertEquals(listOf("quizStart"), pending.map { it.kind })
            success(alice.engine.syncOnce(), "publish only quiz start")
            success(bob.engine.syncOnce(), "notify once on partner start")
            success(bob.engine.syncOnce(), "deduplicate start")
            val start = pending.single()
            assertEquals(listOf(start.id), bob.notifications)
            if (manager.areNotificationsEnabled()) {
                val expected = checkNotNull(quizStartNotification(start.payload))
                withTimeout(5_000) {
                    while (manager.activeNotifications.none { it.tag == start.id &&
                        it.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() == expected.message }) delay(50)
                }
            }
            withContext(Dispatchers.Main) { owner.viewModelStore.clear() }
            val resumed = open(alice)
            resumed.await { it.statuses[quiz.id] == QuizStatus.IN_PROGRESS }
            resumed.start(quiz.id)
            resumed.await { it.questionIndex == 1 && it.answers[0] == 0 }
            resumed.complete(1, 0)
            success(alice.engine.syncOnce(), "first phone completes independently")
            val hidden = bob.api.pull(0)
            assertTrue(hidden.quizScores.isEmpty())
            assertEquals(listOf("quizStart"), hidden.pairEntries.filter { it.kind.startsWith("quiz") }.map { it.kind })
            val b = open(bob)
            b.await { it.statuses[quiz.id] == QuizStatus.PARTNER_STARTED }
            b.start(quiz.id)
            b.await { it.activeQuiz == quiz && it.questionIndex == 0 && it.partnerScores.isEmpty() }
            success(bob.engine.syncOnce(), "second start alone cannot reveal answers")
            assertTrue(bob.entries.observe("quizSheet").first().entries.isEmpty())
            b.complete(0, 1)
            success(bob.engine.syncOnce(), "second sheet unlocks comparison")
            success(alice.engine.syncOnce(), "first phone receives comparison")
            assertTrue(alice.notifications.isEmpty())
            val first = resumed.await { it.outcome != null }
            val second = b.await { it.outcome != null }
            assertEquals(List(7) { 0 }, first.answers)
            assertEquals(List(7) { 1 }, second.answers)
            assertEquals(first.answers, second.outcome!!.partnerAnswers)
            assertEquals(second.answers, first.outcome!!.partnerAnswers)
            assertTrue(bob.entries.observe("quizDraft").first().entries.isEmpty())
            b.retry()
            b.await { it.outcome == null && it.answers.all { answer -> answer == -1 } }
            b.selectOption(2)
            b.await { it.answers[0] == 2 }
            success(bob.engine.syncOnce(), "next attempt keeps draft private")
            assertTrue(alice.api.pull(0).pairEntries.none { it.kind == "quizDraft" })
            success(alice.engine.syncOnce(), "receive second start while reading first result")
            resumed.await { it.outcome == first.outcome && quiz.id in it.previousResults }
            resumed.close()
            resumed.await { it.activeQuiz == null && it.statuses[quiz.id] == QuizStatus.PARTNER_STARTED }
            resumed.previous(quiz.id)
            resumed.await { it.outcome == first.outcome }
            resumed.retry()
            resumed.await { it.activeQuiz == quiz && it.outcome == null && it.answers == List(7) { -1 } }
            assertEquals(1, alice.notifications.size)
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { owner.viewModelStore.clear() }
            for (id in alice.notifications + bob.notifications) manager.cancel(id, 2002)
        }
    }

    private suspend fun exchangeGamePlansAndWishes(alice: ExchangeClient, bob: ExchangeClient) {
        fun id() = UUID.randomUUID().toString()
        val a = alice.entries.observe("round").first().access
        val b = bob.entries.observe("round").first().access
        val round = id()
        val plan = id()
        val topic = id()
        val date = id()
        val first = """{"answer":0,"guess":1}"""
        val second = """{"answer":1,"guess":1}"""
        assertTrue(alice.entries.save("round", round, """{"question":0}""", true, a))
        assertTrue(alice.entries.save("answer", id(), first, true, a, round))
        assertFalse(alice.entries.save("answer", id(), second, true, a, round))
        assertTrue(alice.entries.save("date", date, """{"title":"Walk"}""", true, a))
        val planData = """{"title":"Exam","subject":"Math","date":"2026-12-19"}"""
        val studied = """{"title":"Algebra","otherStatus":"DONE"}"""
        assertTrue(alice.entries.save("plan", plan, planData, true, a))
        assertTrue(alice.entries.save("topic", topic, """{"title":"Algebra"}""", true, a, plan))
        assertTrue(alice.entries.save("favorite", id(), """{"dateId":"$date"}""", false, a))
        val trip = Wish(id(), a.pairId, "Sea", surprise = true, ownerDeviceId = a.ownerDeviceId,
            experience = WishExperience("Beach"), steps = listOf(WishStep(id(), "Tickets")))
        alice.wishes.upsert(trip)
        success(alice.engine.syncOnce(), "publish game and plan")
        success(bob.engine.syncOnce(), "receive game without answer")
        assertTrue(bob.api.pull(0).wishes.none { it.id == trip.id })
        assertEquals(listOf(round), bob.entries.observe("round", "answer").first().entries.map { it.id })
        assertTrue(bob.entries.save("answer", id(), second, true, b, round))
        assertTrue(bob.entries.observe("favorite").first().entries.isEmpty())
        assertEquals(planData, bob.entries.observe("plan").first().entries.single().payload)
        assertTrue(bob.entries.save("topic", topic, studied, true, b, plan))
        assertTrue(bob.entries.remove(date, b))
        assertTrue(alice.entries.save("date", date, """{"title":"Walk tomorrow"}""", true, a))
        assertTrue(alice.entries.save("date", date, """{"title":"Walk later"}""", true, a))
        success(bob.engine.syncOnce(), "finish game and update topic")
        assertEquals(2, bob.entries.observe("answer").first().entries.size)
        alice.wishes.upsert(trip.copy(surprise = false, updatedAt = trip.updatedAt + 1))
        success(alice.engine.syncOnce(), "reveal trip and receive results")
        assertEquals(setOf(first, second), alice.entries.observe("answer").first().entries.map { it.payload }.toSet())
        assertEquals(studied, alice.entries.observe("topic").first().entries.single().payload)
        assertTrue(alice.entries.observe("date").first().entries.isEmpty())
        success(bob.engine.syncOnce(), "receive experience")
        val received = bob.wishes.observeWishes().first().single { it.id == trip.id }
        assertEquals(trip.experience, received.experience)
        assertEquals(trip.steps, received.steps)
        bob.wishes.upsert(received.copy(steps = received.steps.map { it.copy(done = true) }, updatedAt = received.updatedAt + 1))
        success(bob.engine.syncOnce(), "complete step")
        success(alice.engine.syncOnce(), "receive completed step")
        assertTrue(alice.wishes.observeWishes().first().single { it.id == trip.id }.steps.single().done)
        alice.wishes.upsert(trip.copy(updatedAt = trip.updatedAt + 3))
        success(alice.engine.syncOnce(), "make private again")
        bob.wishes.upsert(received.copy(note = "offline", updatedAt = trip.updatedAt + 4))
        success(bob.engine.syncOnce(), "purge formerly public trip")
        assertTrue(bob.wishes.observeWishes().first().none { it.id == trip.id })
        val hidden = bob.wishes.observeWishesIncludingDeleted().first().single { it.id == trip.id }
        assertTrue(hidden.steps.isEmpty() && hidden.experience == null && hidden.note.isEmpty())
    }

    private class ExchangeClient(private val context: Context, vault: InMemoryTokenVault) {
        val database = createDatabase(context)
        val settings = SyncSettingsStore(context, vault)
        val api = SyncApi(settings)
        val preferences = RoomPartnerPreferencesRepository(database, SyncPreferenceSession(settings))
        val entries = RoomPairEntryRepository(database, SyncPreferenceSession(settings))
        private val pair = RoomPairRepository(database.pairDao())
        private val calendar = RoomCalendarRepository(database.eventDao())
        val wishes = RoomWishRepository(database.wishDao())
        private val gifts = RoomGiftRepository(database.giftDao())
        private val pokes = RoomPokeRepository(database.pokeDao())
        private val scores = RoomQuizScoreRepository(database.quizScoreDao())
        val notifications = mutableListOf<String>()
        fun quizzes() = QuizzesViewModel(QuizResultStore(context), scores, entries)
        private val lessons = RoomLessonRepository(database.lessonDao())
        private val tasks = RoomTaskRepository(database.taskDao())
        private val cycle = RoomCycleRepository(database.cycleDayDao(), database.cycleSettingsDao(),
            database.cyclePeriodDao(), database.cycleForecastSettingsDao())
        private val diary = RoomDiaryRepository(database.diaryDao())
        private val reminders = RoomDiaryReminderRepository(database.diaryReminderDao())
        private val status = SyncStatusHolder()
        private val backgroundJob = SupervisorJob()
        private val scope = CoroutineScope(backgroundJob + Dispatchers.Default)
        val needs = mutableListOf<String>()
        val engine = SyncEngine(settings, api, pair, calendar, wishes, gifts, pokes, scores,
            lessons, tasks, cycle, diary, reminders, status, preferencesRepository = preferences, entries = entries,
            quizReceiver = { start -> notifications.add(start.id); QuizNotifier(context).onStarted(start) },
            needReceiver = { need -> needs.add(need.id); app.vdvoem.notify.NeedNotifier(context).onChanged(need) })
        private val pending = PendingChanges(settings, pair, calendar, wishes, gifts, pokes, scores,
            lessons, tasks, cycle, diary, reminders, status, scope, preferencesRepository = preferences, entries = entries)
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
                    assertEquals(CurrentMigrationSchema.VERSION.toLong(), rows.getLong(0))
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
        treats = treats, flowers = flowers, fragrances = fragrances, avoid = avoid, note = note, extra = checkNotNull(extra)
    )

    private fun assertUuid(value: String) {
        assertEquals(value.lowercase(), UUID.fromString(value).toString())
    }

    private companion object {
        const val SERVER_ARGUMENT = "preferencesQaServerUrl"
        const val ENDPOINT = "http://127.0.0.1:18091"
        const val INK = """{"v":1,"bg":0,"ink":"ABABAAAA"}"""
        fun child(root: File, name: String): File = File(root, name).apply { check(mkdir()) }
        val FIELDS_A = PreferenceFields(
            "M / 38", "Шоколад; O'Reilly", "Пионы 🌸", "Цитрус", "Лилии", "Карточка A\n♥", shoeSize = "EU 39",
            dislikedTreats = "Мёд", dislikedFlowers = "Маки", dislikedFragrances = "  Ваниль  ",
            extra = mapOf("ringSize" to "17", "drinks" to "Мятный чай")
        )
        val FIELDS_B = PreferenceFields(
            "L / 42", "Какао", "Розы 🌹", "Древесный", "Орехи", "Карточка B\n♥", shoeSize = "43 EU",
            dislikedTreats = "Карамель", dislikedFlowers = "Тюльпаны 🌷", dislikedFragrances = "Мускус\nКорица"
        )
    }
}
