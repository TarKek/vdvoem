package app.vdvoem.feature.timetable

import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.time.plusDays
import kotlin.io.encoding.Base64
import kotlin.test.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class HomeworkTest {
    private val date = LocalDate(2026, 12, 14)
    private val lesson = Lesson("math", subject = "Алгебра", weekday = 1, startMinute = 510, endMinute = 555)
    private val homework = HomeworkPayload(lesson.subject, "№ 15", date.plusDays(7), lessonId = lesson.id, lessonDate = date)
    private val author = PreferenceAccess("deviceA", "pair", connected = true)
    private val partner = author.copy(ownerDeviceId = "deviceB")
    private val store = MemoryEntries(author)
    private val repo = HomeworkRepository(store)
    private val id = "1ce0db38-6933-4a90-a9c6-1d70a937605c"

    @Test
    fun occurrenceIsIndependentOfDueDateAndOtherLessons() = runTest {
        assertEquals(date.plusDays(7), nextLessonDate(listOf(lesson), lesson.subject, date))
        val wednesday = lesson.copy(id = "other", weekday = 3)
        assertEquals(date.plusDays(2), nextLessonDate(listOf(lesson, wednesday), lesson.subject, date))
        assertEquals(HomeworkResult.SAVED, repo.save(id, homework, false, author, editing = false))
        val changed = homework.copy(dueDate = date.plusDays(2), text = "№ 16", dueMinute = 0)
        assertEquals(HomeworkResult.SAVED, repo.save(id, changed, true, author, editing = true))
        val saved = HomeworkRepository(store).observe().first().items.single()
        assertEquals(changed, saved.payload)
        assertTrue(saved.payload.belongsTo(lesson, date))
        assertFalse(saved.payload.belongsTo(lesson, date.plusDays(7)))
        assertFalse(saved.payload.belongsTo(wednesday, date))
        assertTrue(saved.shared)
        assertEquals(HomeworkResult.SAVED, repo.remove(id, author))
        assertEquals(HomeworkResult.FAILED, repo.save(id, changed, true, author, editing = true))
        assertTrue(repo.observe().first().items.isEmpty())
    }

    @Test
    fun sharedStatusChangesUseOneChildAndNeverReplaceTheAuthorsAssignment() = runTest {
        val original = homework.copy(status = HomeworkStatus.DONE)
        repo.save(id, original, true, author, editing = false)
        store.switch(partner)
        val received = repo.observe().first().items.single()
        assertEquals(HomeworkStatus.TODO, received.myStatus)
        assertEquals(HomeworkStatus.DONE, received.partnerStatus)
        assertEquals(HomeworkResult.FAILED, repo.save(id, homework, true, partner, editing = true))
        assertEquals(HomeworkResult.FAILED, repo.remove(id, partner))
        assertEquals(HomeworkResult.SAVED, repo.setStatus(id, HomeworkStatus.IN_PROGRESS, partner))
        val child = store.rows.single { it.kind == "homeworkStatus" }
        assertTrue(child.shared)
        assertEquals(id, child.parentId)
        assertEquals(setOf("status"), Json.parseToJsonElement(child.payload).jsonObject.keys)
        repo.setStatus(id, HomeworkStatus.DONE, partner)
        assertEquals(child.id, store.rows.single { it.kind == "homeworkStatus" }.id)
        assertEquals(original, repo.observe().first().items.single().payload)
        store.switch(author)
        repo.setStatus(id, HomeworkStatus.TODO, author)
        val own = repo.observe().first().items.single()
        assertEquals(HomeworkStatus.TODO, own.myStatus)
        assertEquals(HomeworkStatus.DONE, own.partnerStatus)
        assertEquals(2, store.rows.size)
        repo.save(id, homework, false, author, editing = true)
        assertNull(repo.observe().first().items.single().partnerStatus)
        store.switch(partner)
        assertTrue(repo.observe().first().items.isEmpty())
        assertEquals(HomeworkResult.FAILED, repo.setStatus(id, HomeworkStatus.DONE, partner))
    }

    @Test
    fun assignmentsBeforePairingKeepTheChosenVisibilityAndAStableId() = runTest {
        val offline = PreferenceAccess(author.ownerDeviceId)
        store.switch(offline)
        val standalone = homework.copy(lessonId = null, lessonDate = null)
        assertEquals(HomeworkResult.SAVED, repo.save(id, standalone, false, offline, editing = false))
        assertFalse(store.rows.single().shared)
        assertEquals(HomeworkResult.SAVED, repo.setStatus(id, HomeworkStatus.IN_PROGRESS, offline))
        assertEquals(HomeworkStatus.IN_PROGRESS, repo.observe().first().items.single().myStatus)
        assertFalse(store.rows.single().shared)
        assertEquals(HomeworkResult.SAVED, repo.save(id, standalone, true, offline, editing = true))
        val shared = store.rows.single()
        assertEquals(id, shared.id)
        assertTrue(shared.shared)
        assertTrue(shared.parentId.isEmpty())
    }

    @Test
    fun badPayloadAndOldPairDoNotLeakOrBreakOtherAssignments() = runTest {
        repo.save(id, homework, true, author, editing = false)
        store.save("homework", "broken", "{}", true, author)
        store.save("homeworkStatus", "orphan", "{\"status\":\"DONE\"}", true, partner, "other")
        assertNull(repo.observe().first().items.single().partnerStatus)
        store.switch(partner.copy(pairId = "new"))
        assertTrue(repo.observe().first().items.isEmpty())
        assertEquals(HomeworkResult.FAILED, repo.save("stale", homework, true, author, editing = false))
        assertFalse(store.rows.any { it.id == "stale" })
    }

    @Test
    fun filtersCombineSubjectAndLocalDeadlineWithMyOwnStatus() {
        val now = LocalDateTime(2026, 12, 14, 9, 0)
        val today = homework.copy(dueDate = date)
        val due = Homework("one", today.copy(dueMinute = 540), true, true)
        val late = Homework("two", today.copy(dueMinute = 539, status = HomeworkStatus.DONE), false, true)
        val completed = late.copy(id = "three", response = HomeworkStatus.DONE)
        val untimed = due.copy(id = "four", payload = today.copy(subject = "English"))
        val next = due.copy(id = "five", payload = today.copy(dueDate = date.plusDays(1)))
        val list = listOf(due, late, completed, untimed, next)
        assertEquals(listOf(late, due, completed), list.filtered(HomeworkPeriod.TODAY, lesson.subject, now))
        assertEquals(listOf(late), list.filtered(HomeworkPeriod.OVERDUE, null, now))
        assertEquals(listOf(next), list.filtered(HomeworkPeriod.TOMORROW, null, now))
        assertFalse(untimed.overdue(LocalDateTime(2026, 12, 14, 23, 59)))
        assertTrue(untimed.overdue(LocalDateTime(2026, 12, 15, 0, 0)))
        assertTrue(list.filtered(HomeworkPeriod.TOMORROW, "English", now).isEmpty())
    }

    @Test
    fun invalidTimesAndIncompleteAssignmentsAreRejected() {
        val draft = HomeworkDraft(id, homework)
        assertTrue(draft.canSave)
        assertNull(draft.minute)
        assertEquals(0, draft.copy(time = "0:00").minute)
        assertEquals(1439, draft.copy(time = "23:59").minute)
        listOf("24:00", "9:60", "9:1", "1", "-1:00").forEach { assertFalse(draft.copy(time = it).canSave) }
        assertFalse(homework.copy(subject = " ").valid())
        assertFalse(homework.copy(text = " ").valid())
        assertFalse(homework.copy(lessonDate = null).valid())
        assertFalse(homework.copy(dueMinute = -1).valid())
    }

    @Test
    fun compressionRetriesAndPhotoOnlyAssignmentsRoundTrip() = runTest {
        val sample = byteArrayOf(-1, -40, -1, -32, -1, -39)
        val image = assertNotNull(encodeHomeworkPhoto { edge, _ ->
            if (edge == PHOTO_EDGE) ByteArray(JPEG_BYTES + 1) else sample
        })
        assertContentEquals(sample, Base64.decode(image))
        val photoOnly = homework.copy(text = "", photos = listOf(image, image))
        assertEquals(HomeworkResult.SAVED, repo.save(id, photoOnly, true, author, editing = false))
        assertEquals(photoOnly, repo.observe().first().items.single().payload)
        assertFalse(photoOnly.copy(photos = List(HOMEWORK_PHOTOS + 1) { image }).valid())
    }

    @Test
    fun aggregateLimitIncludesUtf8AndEscapedJsonAtExactByteBoundary() = runTest {
        val photos = List(HOMEWORK_PHOTOS) { "/9j/" + "A".repeat(339_996) }
        val payload = homework.copy(photos = photos, text = "Русский текст\n\"1\"")
        assertEquals(HomeworkResult.SAVED, repo.save(id, payload, false, author, editing = false))
        val space = HOMEWORK_BYTES - store.rows.single().payload.encodeToByteArray().size
        val full = payload.copy(text = payload.text + "X".repeat(space))
        assertEquals(HomeworkResult.SAVED, repo.save(id, full, false, author, editing = true))
        assertEquals(HOMEWORK_BYTES, store.rows.single().payload.encodeToByteArray().size)
        val overflow = full.copy(text = full.text.dropLast(1) + "Я")
        assertEquals(HomeworkResult.TOO_LARGE, repo.save(id, overflow, false, author, editing = true))
        assertEquals(full, repo.observe().first().items.single().payload)
    }
}

/** Намеренно отдаёт все строки, включая чужие, приватные и осиротевшие. */
private class MemoryEntries(access: PreferenceAccess) : PairEntryRepository {
    private val feed = MutableStateFlow(PairFeed(access, emptyList()))
    val rows get() = feed.value.entries
    fun switch(access: PreferenceAccess) { feed.value = feed.value.copy(access = access) }
    override fun observe(vararg kinds: String) = feed

    override suspend fun save(kind: String, id: String, payload: String, shared: Boolean,
        access: PreferenceAccess, parentId: String): Boolean {
        val row = PairEntry(id, kind, payload, access.ownerDeviceId, access.pairId, shared, 1, 1, parentId)
        feed.value = feed.value.copy(entries = rows.filterNot { it.id == id } + row)
        return true
    }

    override suspend fun remove(id: String, access: PreferenceAccess): Boolean {
        feed.value = feed.value.copy(entries = rows.filterNot { it.id == id })
        return true
    }
}
