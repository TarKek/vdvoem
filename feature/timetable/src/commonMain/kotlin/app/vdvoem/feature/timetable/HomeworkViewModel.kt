@file:OptIn(kotlin.time.ExperimentalTime::class)

package app.vdvoem.feature.timetable

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.LessonRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.time.plusDays
import app.vdvoem.feature.timetable.resources.*
import app.vdvoem.feature.timetable.resources.Res as R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource
import kotlin.time.Clock

internal data class Occurrence(val lessonId: String, val date: LocalDate)

private val timePattern = Regex("[0-9]{1,2}:[0-9]{2}")

internal data class HomeworkDraft(
    val id: String,
    val payload: HomeworkPayload,
    val shared: Boolean = false,
    val editing: Boolean = false,
    val time: String = payload.dueMinute?.let { Lesson.formatMinute(it) }.orEmpty()
) {
    val minute = time.trim().takeIf { it.matches(timePattern) }
        ?.let { Lesson.parseMinute(it) }?.takeIf { it in 0..1439 }
    val invalidTime get() = time.isNotBlank() && minute == null
    val canSave get() = !invalidTime && payload.valid()
}

internal data class HomeworkState(
    val feed: HomeworkFeed? = null,
    val lessons: List<Lesson> = emptyList(),
    val now: LocalDateTime = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()),
    val host: Occurrence? = null,
    val opened: String? = null,
    val draft: HomeworkDraft? = null,
    val busy: Boolean = false,
    val error: StringResource? = null,
    val loadFailed: Boolean = false
) {
    val items get() = feed?.items.orEmpty()
    val selected get() = items.find { it.id == opened }
    val subjects get() = (lessons.map { it.subject } + items.map { it.payload.subject }).distinct().sorted()
}

internal fun nextLessonDate(lessons: List<Lesson>, subject: String, date: LocalDate): LocalDate {
    val today = date.dayOfWeek.isoDayNumber
    val days = lessons.filter { it.subject == subject }.minOfOrNull { (it.weekday - today + 6) % 7 + 1 }
    return date.plusDays(days ?: 1)
}

class HomeworkViewModel(
    private val repository: HomeworkRepository,
    private val lessons: LessonRepository
) : ViewModel() {
    private val mutable = MutableStateFlow(HomeworkState())
    internal val state = mutable.asStateFlow()
    private var current: HomeworkState
        get() = mutable.value
        set(value) { mutable.value = value }
    private var loading: Job? = null

    init { reload() }

    internal fun reload() {
        loading?.cancel()
        current = HomeworkState()
        loading = viewModelScope.launch {
            try {
                combine(repository.observe(), lessons.observe()) { feed, list -> feed to list }.collect { (feed, list) ->
                    val previous = current.takeIf { it.feed?.access == feed.access } ?: HomeworkState()
                    val exists = feed.items.any { it.id == previous.opened }
                    current = previous.copy(feed = feed, lessons = list, opened = previous.opened.takeIf { exists })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                current = HomeworkState(loadFailed = true)
            }
        }
    }

    internal val clock = flow {
        while (true) {
            val now = Clock.System.now()
            emit(now.toLocalDateTime(TimeZone.currentSystemDefault()))
            delay(60_000L - now.toEpochMilliseconds() % 60_000L)
        }
    }

    internal fun add(lesson: Lesson? = null, date: LocalDate? = null, subject: String? = null, dueDate: LocalDate? = null) {
        if (current.busy || current.feed == null) return
        val host = if (lesson != null && date != null) Occurrence(lesson.id, date) else null
        val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
        val name = lesson?.subject ?: subject.orEmpty()
        val due = dueDate ?: nextLessonDate(current.lessons, name, date ?: today)
        val payload = HomeworkPayload(name, "", due, lessonId = host?.lessonId, lessonDate = host?.date)
        current = current.copy(host = host, opened = null, draft = HomeworkDraft(randomUuid(), payload), error = null)
    }

    internal fun show(item: Homework, host: Occurrence? = null) {
        if (!current.busy) current = current.copy(host = host, opened = item.id, draft = null, error = null)
    }

    internal fun edit() {
        val item = current.selected?.takeIf { it.mine && !current.busy } ?: return
        current = current.copy(draft = HomeworkDraft(item.id, item.payload, item.shared, editing = true), error = null)
    }

    internal fun update(transform: (HomeworkDraft) -> HomeworkDraft) {
        val draft = current.draft ?: return
        if (!current.busy) current = current.copy(draft = transform(draft), error = null)
    }

    internal fun photoError(error: StringResource) { current = current.copy(error = error) }

    internal fun dismiss() {
        if (current.busy) return
        current = if (current.draft?.editing == true && current.selected != null) {
            current.copy(draft = null, error = null)
        } else current.copy(host = null, draft = null, opened = null, error = null)
    }

    internal fun save() {
        val draft = current.draft?.takeIf { it.canSave } ?: return
        val payload = draft.payload.copy(subject = draft.payload.subject.trim(), text = draft.payload.text.trim(),
            dueMinute = draft.minute)
        commit { repository.save(draft.id, payload, draft.shared, it, draft.editing) }
    }

    internal fun changeStatus(status: HomeworkStatus) {
        val id = current.opened ?: return
        commit { repository.setStatus(id, status, it) }
    }

    internal fun delete() {
        val item = current.selected?.takeIf { it.mine } ?: return
        commit { repository.remove(item.id, it) }
    }

    private fun commit(action: suspend (PreferenceAccess) -> HomeworkResult) {
        val access = current.feed?.access ?: return
        if (current.busy) return
        current = current.copy(busy = true, error = null)
        viewModelScope.launch {
            val result = try {
                action(access)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                HomeworkResult.FAILED
            }
            if (current.feed?.access != access) return@launch
            current = when (result) {
                HomeworkResult.SAVED -> current.copy(host = null, opened = null, draft = null, busy = false)
                HomeworkResult.TOO_LARGE -> current.copy(busy = false, error = R.string.homework_too_large)
                HomeworkResult.FAILED -> current.copy(busy = false, error = R.string.timetable_error_save)
            }
        }
    }
}
