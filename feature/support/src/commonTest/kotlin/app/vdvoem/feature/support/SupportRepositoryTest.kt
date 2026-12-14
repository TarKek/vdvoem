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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SupportRepositoryTest {
    @Test
    fun allTopicsAreOptionalAndCanBeClearedIndependently() = withStore {
        val initial = repository.observe().first()
        assertTrue(initial.guide.isEmpty)
        assertTrue(feed.value.entries.isEmpty())
        val answers = SupportField.entries.associateWith { "Ответ про ${it.name}\nВторая строка" }
        assertEquals(10, answers.size)
        assertTrue(repository.save(initial, SupportGuide(answers)))
        val loaded = SupportRepository(this).observe().first()
        assertEquals(answers, loaded.guide.answers)
        val withoutWorries = loaded.guide.edit(SupportDraft(SupportField.WORRIED, answer = " \n"))
        assertTrue(repository.save(loaded, withoutWorries))
        assertEquals(answers - SupportField.WORRIED, repository.observe().first().guide.answers)
        assertFalse(SupportDraft(SupportField.CALM, answer = "  ").canSave)
    }

    @Test
    fun customSituationsKeepTheirIdentityAndOrderThroughRenameAndRemoval() = withStore {
        val first = SupportDraft(title = "  После смены ", answer = " Обними меня ")
        val second = SupportDraft(title = "После смены", answer = "Спроси, как день")
        assertFalse(first.copy(title = "  ").canSave)
        assertFalse(first.copy(answer = "\n").canSave)
        val guide = SupportGuide().edit(first).edit(second)
        assertEquals(Situation(first.id, "После смены", "Обними меня"), guide.situations.first())
        assertTrue(repository.save(repository.observe().first(), guide))
        val stored = SupportRepository(this).observe().first()
        val renamed = stored.guide.edit(first.copy(title = "После ночной смены", answer = "Дай мне отдохнуть"))
        assertEquals(listOf(first.id, second.id), renamed.situations.map { it.id })
        assertEquals("После ночной смены", renamed.situations.first().title)
        assertEquals(guide.situations.drop(1), renamed.edit(first.copy(answer = "")).situations)
        assertTrue(stored.guide.answers.isEmpty())
    }

    @Test
    fun offlineGuideIsSharedFromFirstSaveAndEditsKeepItsId() = withStore {
        val draft = SupportDraft(SupportField.WORDS, answer = "Я рядом")
        val guide = SupportGuide().edit(draft)
        assertTrue(repository.save(repository.observe().first(), guide))
        val initial = repository.observe().first()
        val row = assertNotNull(initial.own)
        assertTrue(row.id.matches(Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")))
        assertEquals("support", row.kind)
        assertEquals("", row.parentId)
        assertTrue(row.shared)
        assertFalse(initial.access.connected)
        val edited = guide.edit(draft.copy(answer = "Всё получится"))
        assertTrue(repository.save(initial, edited))
        val afterEdit = repository.observe().first()
        assertTrue(assertNotNull(afterEdit.own).shared)
        assertEquals(row.id, afterEdit.own?.id)
        assertEquals(edited, afterEdit.guide)
        assertEquals(1, feed.value.entries.size)
    }

    @Test
    fun leaveAndRejoinKeepLegacyGuidePrivateUntilExplicitSaveWithoutEdits() = withStore {
        val legacy = partnerRow().copy(ownerDeviceId = "me", pairId = "local", shared = false)
        feed.value = PairFeed(PreferenceAccess("me"), listOf(legacy))
        val offline = repository.observe().first()
        assertTrue(offline.isLegacyPrivate)
        feed.value = PairFeed(connected, listOf(legacy, partnerRow().copy(id = "other")))
        val joined = repository.observe().first()
        assertTrue(joined.isLegacyPrivate)
        assertNotNull(joined.partner)
        assertEquals(0, writes)
        assertFalse(repository.save(offline, offline.guide))
        assertTrue(repository.save(joined, joined.guide))
        val saved = assertNotNull(repository.observe().first().own)
        assertTrue(saved.shared)
        assertEquals(legacy.payload, saved.payload)
        assertEquals(legacy.id, saved.id)
        assertEquals(connected.pairId, saved.pairId)
    }

    @Test
    fun removingOnePrivateAnswerKeepsTheRestPrivateUntilAnOfflineEditIsSaved() = withStore {
        val legacy = partnerRow().copy(ownerDeviceId = "me", pairId = "local", shared = false,
            payload = """{"answers":{"SAD":"Чай","CALM":"Тишина"}}""")
        feed.value = PairFeed(PreferenceAccess("me"), listOf(legacy))
        assertTrue(repository.removeAnswer(repository.observe().first(), SupportDraft(SupportField.SAD)))
        val remaining = repository.observe().first()
        assertTrue(remaining.isLegacyPrivate)
        assertEquals(mapOf(SupportField.CALM to "Тишина"), remaining.guide.answers)
        val edited = remaining.guide.edit(SupportDraft(SupportField.WORDS, answer = "Я рядом"))
        assertTrue(repository.save(remaining, edited))
        assertTrue(assertNotNull(repository.observe().first().own).shared)
    }

    @Test
    fun bothPartnersCanReadEachOthersGuides() = withStore {
        feed.value = PairFeed(connected, listOf(partnerRow()))
        val first = repository.observe().first()
        val mine = SupportGuide(mapOf(SupportField.TIRED to "Чай"))
        assertTrue(repository.save(first, mine))
        val other = connected.copy(ownerDeviceId = "partner")
        feed.value = feed.value.copy(access = other)
        val second = repository.observe().first()
        assertEquals(mine, second.partner)
        assertEquals(first.partner, second.guide)
    }

    @Test
    fun lastAnswerRemovesOnlyOurGuideAndNewGuideIsShared() = withStore {
        val partner = partnerRow()
        feed.value = PairFeed(connected, listOf(partner))
        val answer = SupportDraft(SupportField.CALM, answer = "Ромашковый чай")
        val guide = SupportGuide().edit(answer)
        assertTrue(repository.save(repository.observe().first(), guide))
        val before = repository.observe().first()
        assertTrue(repository.removeAnswer(before, answer))
        val empty = repository.observe().first()
        assertNull(empty.own)
        assertNotNull(empty.partner)
        assertEquals(listOf(partner), feed.value.entries)
        assertTrue(repository.save(empty, guide))
        val after = repository.observe().first()
        assertTrue(assertNotNull(after.own).shared)
        assertNotEquals(before.own?.id, after.own?.id)
    }

    @Test
    fun onlyCurrentSharedPartnerGuideIsReadableAndCannotBeChangedOrRemoved() = withStore {
        val partner = partnerRow()
        feed.value = PairFeed(connected, listOf(partner))
        val visible = repository.observe().first()
        assertNull(visible.own)
        val partnerGuide = assertNotNull(visible.partner)
        assertEquals("Побудь рядом", partnerGuide.answers[SupportField.SAD])
        val forged = visible.copy(own = partner, guide = partnerGuide)
        assertFalse(repository.save(forged, partnerGuide))
        assertFalse(repository.removeAnswer(forged, SupportDraft(SupportField.SAD)))
        assertFalse(repository.save(forged, SupportGuide()))
        assertEquals(0, writes)
        for (row in listOf(partner.copy(shared = false), partner.copy(pairId = "old"),
            partner.copy(payload = "{"), partner.copy(kind = "mood"), partner.copy(parentId = "parent"))) {
            feed.value = PairFeed(connected, listOf(row))
            assertNull(repository.observe().first().partner)
        }
        feed.value = PairFeed(connected.copy(connected = false), listOf(partner))
        assertNull(repository.observe().first().partner)
    }

    @Test
    fun partnerUpdatesPreserveDraftButNewSessionInvalidatesItAndRejectsStaleWrite() = withStore {
        feed.value = PairFeed(connected, listOf(partnerRow()))
        val cards = repository.observe().first()
        val draft = SupportDraft(SupportField.ALONE, answer = "Поговорим вечером")
        val editing = SupportState(cards, draft = draft, confirmation = Confirmation.REMOVE)
        val revoked = editing.receive(cards.copy(partner = null))
        assertNull(revoked.cards?.partner)
        assertEquals(draft, revoked.draft)
        feed.value = PairFeed(connected.copy(pairId = "new"), emptyList())
        val switched = revoked.receive(repository.observe().first())
        assertNull(switched.draft)
        assertNull(switched.confirmation)
        assertFalse(repository.save(cards, SupportGuide().edit(draft)))
        assertTrue(feed.value.entries.isEmpty())
    }

    @Test
    fun oversizedUtf8GuideDoesNotOverwriteTheSavedVersion() = withStore {
        val saved = SupportGuide(mapOf(SupportField.TIRED to "Тихий вечер"))
        assertTrue(repository.save(repository.observe().first(), saved))
        val original = repository.observe().first()
        val expanded = saved.edit(SupportDraft(SupportField.SAD, answer = "Я".repeat(64_000)))
        assertFailsWith<GuideTooLong> { repository.save(original, expanded) }
        assertEquals(1, writes)
        assertEquals(original, repository.observe().first())
    }
}

private val connected = PreferenceAccess("me", "pair", connected = true)
private fun partnerRow() = PairEntry(
    "partner-guide", "support", """{"answers":{"SAD":"Побудь рядом"},"future":true}""",
    "partner", "pair", true, 1, 1
)

private class MemoryStore : PairEntryRepository {
    val repository = SupportRepository(this)
    val feed = MutableStateFlow(PairFeed(PreferenceAccess("me"), emptyList()))
    var writes = 0

    override fun observe(vararg kinds: String): MutableStateFlow<PairFeed> {
        assertEquals(listOf("support"), kinds.toList())
        return feed
    }

    override suspend fun save(kind: String, id: String, payload: String, shared: Boolean, access: PreferenceAccess, parentId: String): Boolean {
        writes++
        if (access != feed.value.access) return false
        val entry = PairEntry(id, kind, payload, access.ownerDeviceId, access.pairId.ifBlank { "local" },
            shared, writes.toLong(), writes.toLong(), parentId)
        feed.value = PairFeed(access, feed.value.entries.filterNot { it.id == id } + entry)
        return true
    }

    override suspend fun remove(id: String, access: PreferenceAccess): Boolean {
        writes++
        if (access != feed.value.access) return false
        feed.value = PairFeed(access, feed.value.entries.filterNot { it.id == id })
        return true
    }
}

// У тестового хранилища все операции синхронны, включая первое значение StateFlow.
private fun withStore(block: suspend MemoryStore.() -> Unit) {
    var outcome: Result<Unit>? = null
    block.startCoroutine(MemoryStore(), object : Continuation<Unit> {
        override val context = EmptyCoroutineContext
        override fun resumeWith(result: Result<Unit>) { outcome = result }
    })
    checkNotNull(outcome).getOrThrow()
}
