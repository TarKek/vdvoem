package app.vdvoem.feature.support

import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.*

class NeedRepositoryTest {
    @Test
    fun editingKeepsIdentityAndClosingDoesNotReviveOldRequest() = withNeeds {
        assertTrue(share(NeedChoice.HUG))
        val original = rows.single()
        assertEquals("need", original.kind)
        assertEquals("", original.parentId)
        assertEquals("""{"choice":"HUG","note":""}""", original.payload)
        assertTrue(original.shared)
        val stale = current()
        assertTrue(share(NeedChoice.HELP, "  После работы  "))
        assertEquals(original.id, rows.single().id)
        assertEquals("После работы", NeedRepository(this).observe().first().mine?.payload?.note)
        assertFalse(repository.apply(stale, NeedChange.Close))
        assertTrue(repository.apply(current(), NeedChange.Close))
        assertNull(current().mine)
        assertTrue(share(NeedChoice.STAY))
        assertNotEquals(original.id, rows.single().id)
    }

    @Test
    fun noticeIsForOneVersionAndOnlyThePartnerCanSendIt() = withNeeds {
        assertTrue(share(NeedChoice.LISTEN))
        val root = rows.single()
        assertFalse(repository.apply(current().copy(partner = current().mine), NeedChange.Notice))
        switchTo("other")
        val before = current()
        assertTrue(repository.apply(before, NeedChange.Notice))
        val reply = rows.single { it.kind == "needAck" }
        assertEquals(root.id, reply.parentId)
        assertEquals("""{"version":1}""", reply.payload)
        assertFalse(repository.apply(current(), NeedChange.Notice))
        switchTo("me")
        assertTrue(assertNotNull(current().mine).noticed)
        assertTrue(share(NeedChoice.LISTEN, "Без советов"))
        assertFalse(assertNotNull(current().mine).noticed)
        switchTo("other")
        assertFalse(repository.apply(before, NeedChange.Notice))
        assertTrue(repository.apply(current(), NeedChange.Notice))
        assertEquals("""{"version":2}""", rows.single { it.id == reply.id }.payload)
        switchTo("me")
        assertTrue(assertNotNull(current().mine).noticed)
        assertTrue(repository.apply(current(), NeedChange.Close))
        switchTo("other")
        assertNull(current().partner)
    }

    @Test
    fun forgedEditRemovalAndStaleSessionCannotWrite() = withNeeds {
        assertTrue(share(NeedChoice.SPACE))
        val snapshot = rows
        switchTo("other")
        val shown = current()
        val forged = shown.copy(mine = shown.partner)
        assertFalse(repository.apply(forged, NeedChange.Close))
        assertFalse(repository.apply(forged, NeedChange.Share(NeedPayload(NeedChoice.HELP, ""))))
        feed.value = PairFeed(shown.access.copy(pairId = "new"), snapshot)
        assertNull(current().partner)
        assertFalse(repository.apply(shown, NeedChange.Notice))
        feed.value = PairFeed(PreferenceAccess("me"), snapshot)
        assertNull(current().mine)
        assertFalse(share(NeedChoice.HUG))
        assertEquals(snapshot, rows)
    }

    @Test
    fun limitsAndMalformedOrPrivateRequests() = withNeeds {
        assertTrue(share(NeedChoice.DISTRACT, "я".repeat(240)))
        val root = rows.single()
        assertFalse(share(NeedChoice.HUG, "я".repeat(241)))
        assertEquals(root, rows.single())
        switchTo("other")
        for (bad in listOf(root.copy(shared = false), root.copy(parentId = "another"),
            root.copy(payload = "{"), root.copy(payload = """{"choice":"UNKNOWN","note":""}"""))) {
            feed.value = PairFeed(feed.value.access, listOf(bad))
            assertNull(current().partner)
        }
    }
}

private class NeedStore : PairEntryRepository {
    val repository = NeedRepository(this)
    val feed = MutableStateFlow(PairFeed(PreferenceAccess("me", "pair", true), emptyList()))
    val rows get() = feed.value.entries
    fun switchTo(owner: String) { feed.value = PairFeed(feed.value.access.copy(ownerDeviceId = owner), rows) }
    suspend fun current() = repository.observe().first()
    suspend fun share(choice: NeedChoice, note: String = "") =
        repository.apply(current(), NeedChange.Share(NeedPayload(choice, note)))

    override fun observe(vararg kinds: String) = feed

    override suspend fun save(kind: String, id: String, payload: String, shared: Boolean,
        access: PreferenceAccess, parentId: String): Boolean {
        val version = (rows.find { it.id == id }?.version ?: 0L) + 1
        val row = PairEntry(id, kind, payload, access.ownerDeviceId, access.pairId, shared, version, version, parentId)
        feed.value = PairFeed(access, rows.filterNot { it.id == id } + row)
        return true
    }

    override suspend fun remove(id: String, access: PreferenceAccess): Boolean {
        feed.value = PairFeed(access, rows.filterNot { it.id == id })
        return true
    }
}

private fun withNeeds(block: suspend NeedStore.() -> Unit) {
    var outcome: Result<Unit>? = null
    block.startCoroutine(NeedStore(), object : Continuation<Unit> {
        override val context = EmptyCoroutineContext
        override fun resumeWith(result: Result<Unit>) { outcome = result }
    })
    checkNotNull(outcome).getOrThrow()
}
