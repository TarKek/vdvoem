package app.vdvoem.feature.timetable.packing

import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.*

private val a = PreferenceAccess("alice", "pair", true)
private val b = PreferenceAccess("bob", "pair", true)
private val date = LocalDate(2028, 2, 29)
private val book = PackingDetails("Учебник", date, Responsibility.OWNER, "lesson-2")

private class PackingEntries : PairEntryRepository {
    val source = MutableStateFlow(PairFeed(a, emptyList()))
    val rows get() = source.value.entries

    override fun observe(vararg kinds: String) = source.map { feed ->
        feed.copy(entries = feed.entries.filter { it.kind in kinds })
    }

    override suspend fun save(
        kind: String, id: String, payload: String, shared: Boolean, access: PreferenceAccess, parentId: String
    ): Boolean {
        if (!shared || access != source.value.access) return false
        val old = rows.find { it.id == id }
        if (kind == "packed" && old != null && old.ownerDeviceId != access.ownerDeviceId) return false
        val next = (old?.version ?: 0L) + 1
        val row = PairEntry(id, kind, payload, old?.ownerDeviceId ?: access.ownerDeviceId, access.pairId,
            shared, next, next, parentId)
        source.value = PairFeed(access, rows.filterNot { it.id == id } + row)
        return true
    }

    // Эмулируем приход tombstone раньше удаления дочерних записей.
    override suspend fun remove(id: String, access: PreferenceAccess): Boolean {
        source.value = PairFeed(access, rows.filterNot { it.id == id })
        return true
    }
}

class PackingTest {
    private val entries = PackingEntries()
    private val repo = PackingRepository(entries)

    private suspend fun view(access: PreferenceAccess): PackingItem {
        entries.source.value = PairFeed(access, entries.rows)
        return repo.observe().first().on(date).single()
    }

    @Test fun partnerEditsRelativeToOriginalCreator() = runTest {
        assertNull(repo.save(a, null, book))
        val partner = view(b)
        assertEquals(Responsibility.OTHER, partner.details.assignment)
        assertNull(repo.save(b, partner.revision, partner.details.copy(assignment = Responsibility.OWNER)))
        val row = entries.rows.single()
        assertEquals("alice", row.ownerDeviceId)
        val json = Json.parseToJsonElement(row.payload).jsonObject
        assertEquals("OTHER", json.getValue("assignment").jsonPrimitive.content)
        assertEquals("2028-02-29", json.getValue("date").jsonPrimitive.content)
        assertEquals(book.copy(assignment = Responsibility.OTHER), view(a).details)
        assertNull(repo.mark(a, view(a).revision, true))
        assertFalse(view(a).ready)
        assertEquals(Responsibility.OWNER, view(b).details.assignment)
        assertNull(repo.mark(b, view(b).revision, true))
        assertTrue(view(a).ready)
    }

    @Test fun bothNeedSeparateMarksAndUncheckingOnlyChangesMine() = runTest {
        assertNull(repo.save(a, null, book.copy(assignment = Responsibility.BOTH)))
        val original = view(a).revision
        assertNull(repo.mark(a, original, true))
        assertFalse(view(b).ready)
        assertTrue(view(b).partner)
        assertFalse(view(b).mine)
        assertNull(repo.mark(b, original, true))
        assertTrue(view(a).ready)
        val mark = view(a).myMarkId
        assertNull(repo.mark(a, original, false))
        assertEquals(mark, view(a).myMarkId)
        assertTrue(view(b).mine)
        assertFalse(view(b).partner)
        assertFalse(view(b).ready)
        assertEquals(setOf("alice", "bob"), entries.rows.filter { it.parentId == original.id }.map { it.ownerDeviceId }.toSet())
        assertEquals(3, entries.rows.size)
        assertNull(repo.save(b, original, book.copy(assignment = Responsibility.NONE)))
        assertTrue(view(a).ready)
        assertTrue(view(b).ready)
    }

    @Test fun staleEditCannotOverwriteConcurrentChangeOrResurrectDeletedParent() = runTest {
        assertNull(repo.save(a, null, book))
        val old = view(a).revision
        assertNull(repo.mark(a, old, true))
        val remote = entries.rows.first { it.kind == "packing" }
        entries.source.value = PairFeed(a, entries.rows.map {
            if (it == remote) it.copy(updatedAt = remote.updatedAt + 1) else it
        })
        assertEquals(PackingError.CHANGED, repo.save(a, old, book.copy(title = "Форма")))
        assertEquals(PackingError.CHANGED, repo.remove(a, old))
        assertEquals(PackingError.CHANGED, repo.mark(a, old, false))
        val current = view(b).revision
        assertNull(repo.remove(b, current))
        assertEquals("packed", entries.rows.single().kind)
        assertTrue(repo.observe().first().items.isEmpty())
        assertEquals(PackingError.REMOVED, repo.save(b, current, book))
        assertEquals(PackingError.REMOVED, repo.mark(b, current, true))
    }

    @Test fun localListsKeepSeparateDaysAndRejectOldAccess() = runTest {
        val local = PreferenceAccess("alice")
        entries.source.value = PairFeed(local, emptyList())
        val next = LocalDate(2028, 3, 1)
        assertNull(repo.save(local, null, book.copy(lessonId = null)))
        assertNull(repo.save(local, null, book.copy(date = next, title = "  учебник  ", lessonId = null)))
        val feed = repo.observe().first()
        assertEquals(1, feed.previous.size)
        assertEquals("учебник", feed.on(next).single().details.title)
        assertNull(feed.on(date).single().details.lessonId)
        assertTrue(entries.rows.none { "lessonId" in it.payload })
        assertEquals(PackingError.WRITE, repo.save(local, null, book.copy(title = "x".repeat(121))))
        entries.source.value = PairFeed(a, emptyList())
        assertEquals(PackingError.CHANGED, repo.save(local, null, book))
        assertTrue(entries.rows.isEmpty())
    }
}
