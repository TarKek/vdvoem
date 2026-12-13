package app.vdvoem.feature.mood

import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MoodRepositoryTest {
    private val me = PreferenceAccess("device", "pair", true)
    private val other = PreferenceAccess("other", "pair", true)
    private val today = LocalDate(2028, 2, 29)
    private val tomorrow = LocalDate(2028, 3, 1)
    private val store = MemoryEntries(me)
    private val repo = MoodRepository(store)

    @Test
    fun offlineMarkAndCommentAreSharedBeforeFirstPairingAndSurviveReopening() = runBlocking {
        val offline = PreferenceAccess(me.ownerDeviceId)
        store.switchTo(offline)
        assertTrue(repo.mark(offline, today, Mood.GOOD))
        val row = store.feed.value.entries.single()
        assertTrue(row.id.matches(Regex("[0-9a-f-]{36}")))
        assertEquals("mood", row.kind)
        assertEquals("", row.parentId)
        assertTrue(row.shared)
        assertEquals("2028-02-29", Json.parseToJsonElement(row.payload).jsonObject.getValue("date").jsonPrimitive.content)
        val restored = MoodRepository(store).observe().first().own(today)
        assertEquals(Mood.GOOD, assertNotNull(restored).mood)
        assertTrue(repo.edit(offline, own(today), Mood.GOOD, "До встречи"))
        val queued = store.feed.value.entries.single()
        assertTrue(queued.shared)
        assertEquals(row.id, queued.id)
        store.feed.value = PairFeed(other, listOf(queued.copy(pairId = other.pairId)))
        assertEquals("До встречи", repo.observe().first().days.single().partner?.comment)
    }

    @Test
    fun detachedMoodStaysPrivateUntilExplicitSaveWithoutEditsInNewPair() = runBlocking {
        repo.mark(me, today, Mood.GOOD)
        repo.edit(me, own(today), Mood.GOOD, "Прежняя запись")
        val offline = PreferenceAccess(me.ownerDeviceId)
        val detached = store.feed.value.entries.single().copy(shared = false, pairId = "local")
        store.feed.value = PairFeed(offline, listOf(detached))
        val initial = own(today)
        val next = me.copy(pairId = "new")
        val nextPartner = other.copy(pairId = next.pairId)
        store.switchTo(next)
        assertEquals(initial, own(today))
        assertFalse(repo.mark(next, today, Mood.LOW))
        assertFalse(repo.edit(offline, initial, initial.mood, initial.comment))
        assertEquals(detached, store.feed.value.entries.single())
        store.switchTo(nextPartner)
        assertTrue(repo.observe().first().days.isEmpty())
        store.switchTo(next)
        assertTrue(repo.edit(next, initial, initial.mood, initial.comment))
        assertTrue(own(today).shared)
        assertEquals(initial.id, own(today).id)
        store.switchTo(nextPartner)
        assertEquals(initial.comment, repo.observe().first().days.single().partner?.comment)
    }

    @Test
    fun legacyPrivateEntryCanBeSavedOfflineWithoutChanges() = runBlocking {
        val offline = PreferenceAccess(me.ownerDeviceId)
        val legacy = PairEntry("legacy", "mood", """{"date":"2028-02-29","mood":"LOW"}""",
            offline.ownerDeviceId, "local", false, 1, 1)
        store.feed.value = PairFeed(offline, listOf(legacy))
        val entry = own(today)
        assertFalse(entry.shared)
        assertTrue(repo.edit(offline, entry, entry.mood, entry.comment))
        assertTrue(store.feed.value.entries.single().shared)
        assertEquals(legacy.id, own(today).id)
    }

    @Test
    fun simultaneousHomeAndScreenTapsUseOneId() = runBlocking {
        val first = async { repo.mark(me, today, Mood.LOW) }
        val second = async { repo.mark(me, today, Mood.GREAT) }
        assertTrue(first.await())
        assertTrue(second.await())
        assertEquals(1, store.feed.value.entries.size)
        assertEquals(Mood.GREAT, repo.observe().first().own(today)?.mood)
        assertEquals(2L, store.feed.value.entries.single().version)
    }

    @Test
    fun bothPartnersSeeMoodAndCommentButOnlyOwnerCanEditOrDelete() = runBlocking {
        repo.mark(me, today, Mood.NEUTRAL)
        val original = own(today)
        assertTrue(original.shared)
        assertTrue(repo.edit(me, original, Mood.GREAT, "  Тёплый вечер  "))
        assertTrue(repo.mark(me, today, Mood.GOOD))
        assertTrue(repo.mark(me, tomorrow, Mood.LOW))
        assertTrue(own(tomorrow).shared)
        assertNotEquals(original.id, own(tomorrow).id)
        store.switchTo(other)
        val visible = assertNotNull(repo.observe().first().session(today).today.partner)
        assertEquals(Mood.GOOD, visible.mood)
        assertEquals(original.id, visible.id)
        assertEquals("Тёплый вечер", visible.comment)
        assertFalse(repo.edit(other, visible, Mood.LOW, ""))
        assertFalse(repo.remove(other, visible))
        assertTrue(repo.mark(other, today, Mood.GREAT))
        assertTrue(repo.edit(other, own(today), Mood.GREAT, "Согласен"))
        store.switchTo(me)
        assertEquals("Согласен", repo.observe().first().session(today).today.partner?.comment)
        assertEquals(visible.comment, own(today).comment)
        assertTrue(repo.remove(me, own(today)))
        store.switchTo(other)
        assertNull(repo.observe().first().session(today).today.partner)
        assertEquals("Согласен", own(today).comment)
    }

    @Test
    fun historyUsesAuthorDatesAndGroupsBothPeopleEvenWhenYesterdayWasEditedLast() = runBlocking {
        repo.mark(me, today, Mood.LOW)
        repo.mark(me, tomorrow, Mood.GREAT)
        store.switchTo(other)
        repo.mark(other, today, Mood.LOW)
        repo.edit(other, own(today), Mood.NEUTRAL, "Усталость")
        store.switchTo(me)
        repo.edit(me, own(today), Mood.GOOD, "Снова хорошо")
        val feed = repo.observe().first()
        assertEquals(listOf(tomorrow, today), feed.days.map { it.date })
        val nextDay = feed.session(tomorrow)
        assertEquals(Mood.GREAT, nextDay.today.own?.mood)
        assertNull(nextDay.today.partner)
        assertEquals(Mood.GOOD, nextDay.history.single().own?.mood)
        assertEquals(Mood.NEUTRAL, nextDay.history.single().partner?.mood)
        assertTrue(repo.remove(me, own(today)))
        val after = repo.observe().first().session(tomorrow)
        assertNull(after.history.single().own)
        assertEquals("Усталость", after.history.single().partner?.comment)
        assertEquals(nextDay.today, after.today)
    }

    @Test
    fun invalidDataAndPrivateOrUnrelatedPartnerEntriesNeverReachUi() = runBlocking {
        repo.mark(me, today, Mood.GOOD)
        val row = store.feed.value.entries.single()
        val partner = row.copy(ownerDeviceId = other.ownerDeviceId, shared = true)
        store.feed.value = PairFeed(me, listOf(
            row, partner.copy(id = "a", pairId = "previous"), partner.copy(id = "b", shared = false),
            partner.copy(id = "c", payload = "{"), partner.copy(id = "d", payload = row.payload.replace("GOOD", "FUTURE")),
            partner.copy(id = "e", payload = row.payload.replace("02-29", "02-30")),
            partner.copy(id = "f", kind = "support"), partner.copy(id = "g", parentId = row.id)
        ))
        val day = repo.observe().first().days.single()
        assertNull(day.partner)
        assertEquals(Mood.GOOD, day.own?.mood)
        store.feed.value = PairFeed(me.copy(connected = false), listOf(partner))
        assertTrue(repo.observe().first().days.isEmpty())
    }

    @Test
    fun rejectsStaleEditorAndStaleAccessWithoutRepublishing() = runBlocking {
        repo.mark(me, today, Mood.GOOD)
        val old = own(today)
        repo.mark(me, today, Mood.GREAT)
        assertFalse(repo.edit(me, old, Mood.LOW, ""))
        assertFalse(repo.remove(me, old))
        val current = own(today)
        store.switchTo(me.copy(pairId = "new"))
        assertFalse(repo.mark(me, today, Mood.LOW))
        assertFalse(repo.edit(me, current, Mood.LOW, ""))
        assertFalse(repo.remove(me, current))
        assertEquals(current, own(today))
    }

    @Test
    fun commentLimitAndWriteFailuresPreservePreviousVersion() = runBlocking {
        repo.mark(me, today, Mood.NEUTRAL)
        val long = "я".repeat(COMMENT_LIMIT)
        assertTrue(repo.edit(me, own(today), Mood.GREAT, long))
        val saved = own(today)
        assertFalse(repo.edit(me, saved, Mood.GREAT, long + "!"))
        store.reject = true
        assertFalse(repo.mark(me, today, Mood.LOW))
        assertFalse(repo.edit(me, saved, Mood.GREAT, ""))
        assertFalse(repo.remove(me, saved))
        assertEquals(saved, own(today))
    }

    private suspend fun own(date: LocalDate) = assertNotNull(repo.observe().first().own(date))

    /** Намеренно отдаёт все записи, чтобы проверить границу доступа самого модуля. */
    private class MemoryEntries(initial: PreferenceAccess) : PairEntryRepository {
        val feed = MutableStateFlow(PairFeed(initial, emptyList()))
        var reject = false

        fun switchTo(access: PreferenceAccess) { feed.value = feed.value.copy(access = access) }

        override fun observe(vararg kinds: String) = feed.also { assertEquals(listOf("mood"), kinds.toList()) }

        override suspend fun save(
            kind: String, id: String, payload: String, shared: Boolean, access: PreferenceAccess, parentId: String
        ): Boolean {
            yield()
            if (reject || access != feed.value.access) return false
            val rows = feed.value.entries
            val old = rows.singleOrNull { it.id == id }
            val row = PairEntry(id, kind, payload, access.ownerDeviceId, access.pairId, shared,
                (rows.maxOfOrNull { it.updatedAt } ?: 0L) + 1, (old?.version ?: 0L) + 1, parentId)
            feed.value = PairFeed(access, rows.filterNot { it.id == id } + row)
            return true
        }

        override suspend fun remove(id: String, access: PreferenceAccess): Boolean {
            if (reject || access != feed.value.access) return false
            feed.value = PairFeed(access, feed.value.entries.filterNot { it.id == id })
            return true
        }
    }
}
