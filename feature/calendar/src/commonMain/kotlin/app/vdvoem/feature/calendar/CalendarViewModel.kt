@file:OptIn(kotlin.time.ExperimentalTime::class)

package app.vdvoem.feature.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.upcomingDate
import app.vdvoem.core.domain.model.birthdays
import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.time.*
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Фильтр списка по ближайшему вступлению события. */
enum class CalendarFilter { ALL, TODAY, WEEK, MONTH }

/** Порядок событий в списке. */
enum class CalendarSort { NEAREST, ALPHABET }

data class EventUi(
    val id: String,
    val pairId: String,
    val title: String,
    /** Ближайшее вступление: для годовщин — этот год или следующий. */
    val date: LocalDate,
    /** Исходная сохранённая дата — нужна для режима правки. */
    val dateMillis: Long,
    val annual: Boolean,
    val daysLeft: Long,
    /**
     * День рождения из профиля пары: показываем, но не редактируем —
     * дата меняется в профиле, а не в календаре.
     */
    val isBirthday: Boolean = false
)

data class CalendarUiState(
    val events: List<EventUi> = emptyList(),
    val totalCount: Int = 0,
    val filter: CalendarFilter = CalendarFilter.ALL,
    val sort: CalendarSort = CalendarSort.NEAREST,
    val next: EventUi? = null,
    /** Включены ли напоминания о событиях (DataStore модуля). */
    val remindersEnabled: Boolean = false,
    /** За сколько дней и в котором часу приходит напоминание. */
    val reminders: ReminderSettings = ReminderSettings(),
    /** До первого совместного результата событий и профиля отсутствие записи ещё не означает удаление. */
    val loading: Boolean = true,
    /** Полный список для редактора: фильтр экрана не должен скрывать редактируемую запись. */
    val editableEvents: List<EventUi> = events.filterNot { it.isBirthday }
)

class CalendarViewModel(
    private val calendarRepository: CalendarRepository,
    private val pairRepository: PairRepository,
    private val reminderPreferences: ReminderPreferences? = null,
    private val now: () -> Long = ::currentTimeMillis,
    private val zone: () -> TimeZone = { TimeZone.currentSystemDefault() }
) : ViewModel() {
    private val refresh = MutableStateFlow(0)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val dates = refresh.transformLatest<Int, LocalDate> {
        while (true) {
            val timeZone = zone()
            val today = Instant.fromEpochMilliseconds(now()).toLocalDateTime(timeZone).date
            emit(today)
            val midnight = today.plusDays(1).atStartOfDayIn(timeZone).toEpochMilliseconds()
            delay((midnight - now()).coerceAtLeast(1L))
        }
    }

    fun refreshDate() {
        refresh.value++
    }

    private val filter = MutableStateFlow(CalendarFilter.ALL)
    private val sort = MutableStateFlow(CalendarSort.NEAREST)

    val state: StateFlow<CalendarUiState> =
        combine(
            calendarRepository.observeEvents(),
            pairRepository.observe(),
            combine(filter, sort) { selected, order -> selected to order },
            reminderPreferences?.settings ?: flowOf(ReminderSettings()),
            dates
        ) { events, pair, options, reminders, today ->
            buildState(events, pair, options.first, options.second, reminders, today)
        }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = CalendarUiState()
            )

    fun setRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch { reminderPreferences?.setEnabled(enabled) }
    }

    fun setReminderLeadDays(days: Int) {
        viewModelScope.launch { reminderPreferences?.setLeadDays(days) }
    }

    /** В котором часу присылать напоминания. */
    fun setReminderHour(hour: Int) {
        viewModelScope.launch { reminderPreferences?.setHour(hour) }
    }

    fun setFilter(value: CalendarFilter) {
        filter.value = value
    }

    fun setSort(value: CalendarSort) {
        sort.value = value
    }

    /** Создаёт событие при `id == null`, иначе обновляет существующее. */
    fun saveEvent(id: String?, title: String, dateMillis: Long, annual: Boolean) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val existing = id?.let { key ->
                calendarRepository.observeEvents().first().firstOrNull { it.id == key && it.deletedAt == null }
                    ?: return@launch
            }
            val pairId = existing?.pairId ?: pairRepository.getOrCreateLocal().id
            calendarRepository.upsert(
                CalendarEvent(
                    id = id ?: randomUuid(),
                    pairId = pairId,
                    title = clean,
                    dateMillis = Dates.startOfDay(Dates.toLocalDate(dateMillis)),
                    annual = annual,
                    updatedAt = if (existing == null) now() else maxOf(now(), existing.updatedAt + 1)
                )
            )
        }
    }

    fun deleteEvent(id: String) {
        viewModelScope.launch { calendarRepository.delete(id) }
    }

    private fun buildState(
        events: List<CalendarEvent>,
        pair: Pair?,
        selected: CalendarFilter,
        order: CalendarSort,
        reminders: ReminderSettings,
        today: LocalDate
    ): CalendarUiState {
        val all = events.map { event ->
            val date = Dates.nextOccurrence(event.dateMillis, event.annual, today)
            EventUi(
                id = event.id,
                pairId = event.pairId,
                title = event.title,
                date = date,
                dateMillis = event.dateMillis,
                annual = event.annual,
                daysLeft = Dates.daysUntil(date, today)
            )
        } + pair.birthdayEvents(today)
        val byNearest = sortEvents(all)
        val visible = all.filter { it.matches(selected, today) }
        return CalendarUiState(
            events = when (order) {
                CalendarSort.NEAREST -> sortEvents(visible)
                CalendarSort.ALPHABET ->
                    visible.sortedBy { it.title.lowercase() }
            },
            totalCount = all.size,
            filter = selected,
            sort = order,
            remindersEnabled = reminders.enabled,
            reminders = reminders,
            // Ближайшее событие показываем в hero независимо от выбранного порядка.
            next = byNearest.firstOrNull { it.daysLeft >= 0 },
            loading = false,
            editableEvents = all.filterNot { it.isBirthday }
        )
    }

    /**
     * Ближайшее событие сверху, прошедшие — ниже и от свежих к старым.
     * Годовщины уже приведены к следующему вступлению, поэтому сортировка по дате корректна.
     */
    private fun sortEvents(items: List<EventUi>): List<EventUi> {
        val (upcoming, past) = items.partition { it.daysLeft >= 0 }
        val byDate = compareBy<EventUi>({ it.date }, { it.title })
        return upcoming.sortedWith(byDate) +
            past.sortedWith(compareByDescending<EventUi> { it.date }.thenBy { it.title })
    }

    private fun EventUi.matches(selected: CalendarFilter, today: LocalDate): Boolean =
        when (selected) {
            CalendarFilter.ALL -> true
            CalendarFilter.TODAY -> daysLeft == 0L
            CalendarFilter.WEEK -> daysLeft in 0..WEEK_FILTER_DAYS
            CalendarFilter.MONTH ->
                daysLeft >= 0 && date.year == today.year && date.month == today.month
        }

    /**
     * Дни рождения из профиля пары как события: без строки в базе они всегда
     * совпадают с профилем, а правка даты не требует ни миграции, ни синка.
     */
    private fun Pair?.birthdayEvents(today: LocalDate): List<EventUi> {
        val pair = this ?: return emptyList()
        return pair.birthdays().map { birthday ->
            val date = birthday.upcomingDate(today)
            EventUi(
                id = birthday.eventId,
                pairId = pair.id,
                title = birthday.name,
                date = date,
                dateMillis = birthday.dateMillis,
                annual = true,
                daysLeft = Dates.daysUntil(date, today),
                isBirthday = true
            )
        }
    }

    private companion object {
        const val WEEK_FILTER_DAYS = 7L
    }
}
