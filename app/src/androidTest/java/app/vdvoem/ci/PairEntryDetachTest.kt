package app.vdvoem.ci

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import app.vdvoem.core.data.db.createDatabase
import app.vdvoem.core.data.repository.RoomPairEntryRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.repository.PreferenceSession
import app.vdvoem.core.domain.repository.PublishedEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class PairEntryDetachTest {
    private fun id() = UUID.randomUUID().toString()
    private val pair = PreferenceAccess(id(), id(), true)
    private val offline = PreferenceAccess(pair.ownerDeviceId)
    private val session = object : PreferenceSession {
        override val state = MutableStateFlow(pair)
        override suspend fun current() = state.value
    }

    private fun withDatabase(test: suspend (RoomPairEntryRepository, () -> RoomPairEntryRepository) -> Unit) = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, id()).apply { check(mkdirs()) }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String) = File(root, File(name).name)
        }
        var database = createDatabase(context)
        try {
            test(RoomPairEntryRepository(database, session)) {
                database.close()
                database = createDatabase(context)
                RoomPairEntryRepository(database, session)
            }
        } finally {
            database.close()
            root.deleteRecursively()
        }
    }

    @Test fun queuedEditsSurviveRecoveryAndAnotherPair() = withDatabase { entries, reopen ->
        val date = id()
        val plan = id()
        val topic = id()
        val deleted = id()
        val partnerPlan = PublishedEntry(plan, "plan", "{}", id(), pair.pairId, 1, 1)
        entries.merge(listOf(partnerPlan), pair)
        assertTrue(entries.save("plan", plan, "{\"edited\":true}", true, pair))
        assertTrue(entries.save("topic", topic, "{}", true, pair, plan))
        assertTrue(entries.save("date", date, "{}", true, pair))
        assertTrue(entries.save("date", deleted, "{}", true, pair))
        assertTrue(entries.remove(deleted, pair))
        val expected = entries.pending(pair).toSet()
        assertEquals(4, expected.size)
        val quiz = id()
        assertTrue(entries.save("quizStart", quiz, "{}", true, pair))
        assertTrue(entries.save("quizDraft", id(), "{}", false, pair, quiz))
        session.state.value = offline
        entries.detach()
        val recovered = reopen()
        recovered.detach()
        assertTrue(recovered.observe("date", "plan", "topic").first().entries.isEmpty())
        val other = pair.copy(pairId = id())
        session.state.value = other
        assertEquals(0, recovered.pendingCount().first())
        assertTrue(recovered.pending(other).isEmpty())
        assertFalse(recovered.save("date", date, "{}", true, other))
        session.state.value = offline
        recovered.detach()
        session.state.value = pair
        recovered.merge(listOf(partnerPlan), pair)
        assertEquals(expected, recovered.pending(pair).toSet())
        assertTrue(recovered.observe("quizStart", "quizDraft").first().entries.isEmpty())
        session.state.value = offline
        recovered.detach()
        session.state.value = pair
        recovered.merge(listOf(partnerPlan.copy(deletedAt = 2, payload = "")), pair)
        assertEquals(setOf(date, deleted), recovered.pending(pair).map { it.id }.toSet())
    }

    @Test fun liveOriginalAndLeaveTombstoneBothPreserveOnePrivateCopy() = withDatabase { entries, _ ->
        val task = id()
        assertTrue(entries.save("homework", task, "{}", true, pair))
        val original = entries.pending(pair).single()
        entries.merge(listOf(original), pair)
        session.state.value = offline
        entries.detach()
        val privateText = "{\"note\":\"private\"}"
        assertTrue(entries.save("homework", task, privateText, false, offline))
        entries.detach()
        session.state.value = pair
        for (remote in listOf(original, original.copy(payload = "", deletedAt = 1, version = 8))) {
            entries.merge(listOf(remote), pair)
            val only = entries.observe("homework").first().entries.single()
            assertFalse(only.shared)
            assertEquals(privateText, only.payload)
            assertTrue(entries.pending(pair).isEmpty())
        }
        assertTrue(entries.save("homework", task, privateText, true, pair))
        assertTrue(entries.pending(pair).single().version > 8)
    }
}
