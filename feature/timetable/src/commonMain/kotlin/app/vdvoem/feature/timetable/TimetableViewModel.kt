@file:OptIn(kotlin.time.ExperimentalTime::class)

package app.vdvoem.feature.timetable

import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.repository.LessonRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.time.*
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.feature.timetable.resources.*
import app.vdvoem.feature.timetable.resources.Res as R
import org.jetbrains.compose.resources.StringResource
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** Сколько дней показываем в горизонтальной ленте дат: две недели от понедельника. */
const val TIMETABLE_STRIP_DAYS = 14

/** Понедельник недели, в которую попадает [date]. */
fun weekStart(date: LocalDate): LocalDate =
    date.minusDays((date.dayOfWeek.isoDayNumber - 1).toLong())

/**
 * Сколько ждать до следующей полуночи. Небольшой запас гарантирует, что после
 * пробуждения [Dates.today] уже вернёт новый день. Учитывается переход часового пояса.
 */
internal fun millisUntilNextMidnight(
    now: LocalDateTime,
    timeZone: TimeZone = TimeZone.currentSystemDefault()
): Long = millisUntilNextMidnight(now.toInstant(timeZone), timeZone)

internal fun millisUntilNextMidnight(
    now: Instant,
    timeZone: TimeZone
): Long = (
    now.toLocalDateTime(timeZone).date.plusDays(1).atStartOfDayIn(timeZone).toEpochMilliseconds() -
        now.toEpochMilliseconds()
    ).coerceAtLeast(1_000L) + 1_000L

/** Черновик урока в диалоге: null — диалог закрыт. */
data class LessonDraft(
    val id: String? = null,
    val subject: String = "",
    val weekday: Int = 1,
    val start: String = "9:00",
    val end: String = "9:45",
    val room: String = "",
    val teacher: String = "",
    val textbookBy: String = "",
    val error: StringResource? = null
)

data class TimetableUiState(
    val lessons: List<Lesson> = emptyList(),
    val draft: LessonDraft? = null,
    val selectedDate: LocalDate = Dates.today(),
    /** Текущая дата: двигается в полночь, даже если экран остаётся открытым. */
    val today: LocalDate = Dates.today()
) {
    /** Уроки выбранного дня, по времени. */
    val dayLessons: List<Lesson>
        get() = lessons
            .filter { it.weekday == selectedDate.dayOfWeek.isoDayNumber }
            .sortedBy { it.startMinute }

    val isEmpty: Boolean
        get() = lessons.isEmpty()
}

class TimetableViewModel(
    private val repository: LessonRepository,
    private val pairRepository: PairRepository,
    private val todayProvider: () -> LocalDate = Dates::today,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val initialToday = todayProvider()
    private val draft = MutableStateFlow(restoreDraft())
    private var revision = 0L
    private var savingRevision: Long? = null
    private val selectedDate = MutableStateFlow(initialToday)
    private val today = MutableStateFlow(initialToday)
    private val _state = MutableStateFlow(
        TimetableUiState(draft = draft.value, selectedDate = initialToday, today = initialToday)
    )
    private var loadedLessons: List<Lesson>? = null

    val state: StateFlow<TimetableUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                repository.observe().onEach { lessons ->
                    loadedLessons = lessons.filter { it.deletedAt == null }
                },
                draft,
                selectedDate,
                today
            ) { lessons, editing, date, currentDate ->
                TimetableUiState(
                    lessons = lessons.filter { it.deletedAt == null },
                    draft = editing,
                    selectedDate = date,
                    today = currentDate
                )
            }.collect { _state.value = it }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(millisUntilNextMidnight(Clock.System.now(), TimeZone.currentSystemDefault()))
                refreshToday()
            }
        }
    }

    /** Обновляет «сегодня» при возврате в foreground и после полуночи. */
    fun refreshToday() {
        today.value = todayProvider()
    }

    fun selectDate(date: LocalDate) {
        selectedDate.value = date
    }

    /**
     * Читает выбранную дату напрямую, а не из асинхронно обновлённого UI-state:
     * иначе быстрый тап «другая дата → добавить» создаёт урок со старым weekday.
     */
    fun addLesson(weekday: Int = selectedDate.value.dayOfWeek.isoDayNumber) {
        setDraft(LessonDraft(weekday = weekday))
    }

    fun edit(lesson: Lesson) {
        setDraft(LessonDraft(
            id = lesson.id,
            subject = lesson.subject,
            weekday = lesson.weekday,
            start = Lesson.formatMinute(lesson.startMinute),
            end = Lesson.formatMinute(lesson.endMinute),
            room = lesson.room,
            teacher = lesson.teacher,
            textbookBy = lesson.textbookBy
        ))
    }

    fun update(transform: (LessonDraft) -> LessonDraft) {
        setDraft(draft.value?.let(transform))
    }

    fun dismiss() {
        setDraft(null)
    }

    fun save() {
        val current = draft.value ?: return
        val version = revision
        if (savingRevision == version) return
        val subject = current.subject.trim()
        if (subject.isBlank()) {
            setDraft(current.copy(error = R.string.timetable_error_subject))
            return
        }
        val start = Lesson.parseMinute(current.start)
        val end = Lesson.parseMinute(current.end)
        if (start == null || end == null) {
            setDraft(current.copy(error = R.string.timetable_error_time))
            return
        }
        if (end <= start) {
            setDraft(current.copy(error = R.string.timetable_error_order))
            return
        }
        if (current.id != null && loadedLessons == null) {
            setDraft(current.copy(error = R.string.timetable_error_loading))
            return
        }
        val existing = current.id?.let { id -> loadedLessons?.firstOrNull { it.id == id } }
        if (current.id != null && existing == null) {
            setDraft(current.copy(error = R.string.timetable_error_missing))
            return
        }
        val lesson = Lesson(
            id = current.id ?: randomUuid(),
            pairId = existing?.pairId.orEmpty(),
            subject = subject,
            weekday = current.weekday.coerceIn(1, 7),
            startMinute = start,
            endMinute = end,
            room = current.room.trim(),
            teacher = current.teacher.trim(),
            textbookBy = current.textbookBy.trim(),
            updatedAt = maxOf(currentTimeMillis(), (existing?.updatedAt ?: 0L) + 1)
        )
        savingRevision = version
        viewModelScope.launch {
            try {
                val pairId = lesson.pairId.ifBlank { pairRepository.getOrCreateLocal().id }
                repository.save(lesson.copy(pairId = pairId))
                if (revision == version) setDraft(null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (revision == version) setDraft(current.copy(error = R.string.timetable_error_save))
            } finally {
                if (savingRevision == version) savingRevision = null
            }
        }
    }

    fun delete() {
        val current = draft.value ?: return
        val id = current.id ?: return
        val existing = state.value.lessons.firstOrNull { it.id == id } ?: return
        val version = revision
        viewModelScope.launch {
            try {
                repository.delete(existing)
                if (revision == version) setDraft(null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (revision == version) setDraft(current.copy(error = R.string.timetable_error_save))
            }
        }
    }

    private fun restoreDraft(): LessonDraft? {
        if (savedStateHandle.get<Boolean>("lesson.draft.open") != true) return null
        return LessonDraft(
            id = savedStateHandle["lesson.draft.id"],
            subject = savedStateHandle["lesson.draft.subject"] ?: "",
            weekday = savedStateHandle["lesson.draft.weekday"] ?: 1,
            start = savedStateHandle["lesson.draft.start"] ?: "9:00",
            end = savedStateHandle["lesson.draft.end"] ?: "9:45",
            room = savedStateHandle["lesson.draft.room"] ?: "",
            teacher = savedStateHandle["lesson.draft.teacher"] ?: "",
            textbookBy = savedStateHandle["lesson.draft.textbookBy"] ?: "",
            error = restoreLessonError(savedStateHandle["lesson.draft.error"])
        )
    }

    private fun setDraft(value: LessonDraft?) {
        revision++
        if (value == null) {
            savedStateHandle.keys().filter { it.startsWith("lesson.draft.") }
                .forEach { savedStateHandle.remove<Any?>(it) }
        } else {
            savedStateHandle["lesson.draft.open"] = true
            savedStateHandle["lesson.draft.id"] = value.id
            savedStateHandle["lesson.draft.subject"] = value.subject
            savedStateHandle["lesson.draft.weekday"] = value.weekday
            savedStateHandle["lesson.draft.start"] = value.start
            savedStateHandle["lesson.draft.end"] = value.end
            savedStateHandle["lesson.draft.room"] = value.room
            savedStateHandle["lesson.draft.teacher"] = value.teacher
            savedStateHandle["lesson.draft.textbookBy"] = value.textbookBy
            savedStateHandle["lesson.draft.error"] = value.error?.let(::lessonErrorKey)
        }
        draft.value = value
        _state.value = _state.value.copy(draft = value)
    }
}

private fun lessonErrorKey(message: StringResource): String = when (message) {
    R.string.timetable_error_subject -> "subject"
    R.string.timetable_error_time -> "time"
    R.string.timetable_error_order -> "order"
    R.string.timetable_error_loading -> "loading"
    R.string.timetable_error_missing -> "missing"
    else -> "save"
}

private fun restoreLessonError(value: Any?): StringResource? = when (value) {
    "subject" -> R.string.timetable_error_subject
    "time" -> R.string.timetable_error_time
    "order" -> R.string.timetable_error_order
    "loading" -> R.string.timetable_error_loading
    "missing" -> R.string.timetable_error_missing
    "save" -> R.string.timetable_error_save
    else -> null
}
