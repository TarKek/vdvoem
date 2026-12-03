package app.vdvoem.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.R
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.DiaryEntry
import app.vdvoem.core.domain.model.DiaryReminder
import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.Poke
import app.vdvoem.core.domain.model.SharedTask
import app.vdvoem.core.domain.model.birthdays
import app.vdvoem.core.domain.model.upcomingDate
import app.vdvoem.core.domain.cycle.CycleStats
import app.vdvoem.core.domain.cycle.buildForecast
import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.repository.CycleRepository
import app.vdvoem.core.domain.repository.DiaryReminderRepository
import app.vdvoem.core.domain.repository.DiaryRepository
import app.vdvoem.core.domain.repository.GiftRepository
import app.vdvoem.core.domain.repository.LessonRepository
import app.vdvoem.core.domain.repository.TaskRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.repository.PokeRepository
import app.vdvoem.core.domain.device.DeviceIdentity
import app.vdvoem.core.domain.repository.WishRepository
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.feature.notes.data.Note
import app.vdvoem.feature.notes.data.NotesRepository
import app.vdvoem.core.domain.settings.ReminderLeadSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

internal data class TodayItems<T>(val items: List<T>, val loadFailed: Boolean = false)

/** Ошибка чтения не маскируется пустым списком; после паузы подписка восстанавливается. */
internal fun <T> Flow<List<T>>.retryTodayItems(): Flow<TodayItems<T>> =
    map { TodayItems(it) }.retryWhen { cause, _ ->
        if (cause is CancellationException) throw cause
        emit(TodayItems(emptyList(), loadFailed = true))
        delay(5_000L)
        true
    }

/** Ближайшее событие календаря или день рождения пары и сколько дней до него: 0 — сегодня. */
data class TodayEvent(
    val title: String,
    val daysUntil: Long,
    val isBirthday: Boolean = false
)

data class DashboardUiState(
    val pair: Pair? = null,
    val events: List<CalendarEvent> = emptyList(),
    val nextEvent: CalendarEvent? = null,
    val eventCount: Int = 0,
    val wishCount: Int = 0,
    val giftCount: Int = 0,
    val lastPoke: Poke? = null,
    val pokes: List<Poke> = emptyList(),
    /** Прогноз цикла для карточки-виджета; null, если данных ещё нет. */
    val cycleStats: CycleStats? = null,
    /** Текущая дата: обновляется в полночь, чтобы «Сегодня» не замирало на вчера. */
    val today: LocalDate = Dates.today(),
    /** Уроки сегодняшнего дня недели — для кнопки «Сегодня» на карточке пары. */
    val todayLessons: List<Lesson> = emptyList(),
    /** Напоминания дневника на сегодня — по времени, от ближайшего. */
    val todayReminders: List<DiaryReminder> = emptyList(),
    /** Запись дневника за сегодня; null, если её ещё нет. */
    val todayEntry: DiaryEntry? = null,
    /** Активные дела без срока, с сегодняшним сроком или просроченные. */
    val todayTasks: List<SharedTask> = emptyList(),
    /** Три последние изменённые личные заметки для шторки «Сегодня». */
    val todayNotes: List<Note> = emptyList(),
    val taskError: Int? = null,
    val todayTasksLoadFailed: Boolean = false,
    val todayNotesLoadFailed: Boolean = false,
    /** Ближайшие события в пределах срока напоминаний (0 — сегодня). */
    val upcomingEvents: List<TodayEvent> = emptyList()
)

class DashboardViewModel(
    private val pairRepository: PairRepository,
    private val calendarRepository: CalendarRepository,
    private val wishRepository: WishRepository,
    private val giftRepository: GiftRepository,
    private val pokeRepository: PokeRepository,
    private val cycleRepository: CycleRepository,
    private val lessonRepository: LessonRepository,
    private val diaryReminderRepository: DiaryReminderRepository,
    private val diaryRepository: DiaryRepository,
    private val taskRepository: TaskRepository,
    private val notesRepository: NotesRepository,
    private val reminderLeadSettings: ReminderLeadSettings,
    private val deviceIdentity: DeviceIdentity
) : ViewModel() {

    private val taskError = MutableStateFlow<Int?>(null)

    /**
     * Текущая дата отдельным потоком: приложение может висеть открытым через полночь,
     * и тогда «сегодня» должно переехать само — и в уроках, и в заголовке шторки.
     */
    private val todayFlow = flow {
        while (true) {
            val today = Dates.today()
            emit(today)
            val nextMidnight = today.plusDays(1).atStartOfDay(ZoneId.systemDefault())
            val waitMs = Duration.between(LocalDateTime.now(), nextMidnight).toMillis()
            delay(waitMs.coerceAtLeast(1_000L) + 1_000L)
        }
    }.distinctUntilChanged()

    /** Уроки сегодняшнего дня недели: расписание циклическое, привязка — к дню недели. */
    private val todayLessonsFlow = combine(lessonRepository.observe(), todayFlow) { lessons, today ->
        val weekday = today.dayOfWeek.value
        lessons
            .filter { it.deletedAt == null && it.weekday == weekday }
            .sortedBy { it.startMinute }
    }

    /** Дата и уроки вместе: в состоянии они всегда согласованы. */
    private val todayStateFlow = combine(todayFlow, todayLessonsFlow) { today, lessons ->
        today to lessons
    }

    /**
     * Напоминания дневника на сегодня.
     *
     * `remindAt` — точный момент, поэтому день считается в поясе устройства, а не в UTC,
     * как у дат без времени: иначе напоминание в 01:00 могло бы попасть во «вчера».
     */
    private val todayRemindersFlow = combine(
        diaryReminderRepository.observeReminders(),
        todayFlow
    ) { reminders, today ->
        reminders
            .filter { reminder ->
                reminder.isActive &&
                    Instant.ofEpochMilli(reminder.remindAt)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate() == today
            }
            .sortedBy { it.remindAt }
    }

    /**
     * Запись дневника за сегодня: одна на день, поэтому берём первую не удалённую.
     *
     * Дата записи хранится UTC-полночью, как у событий, — сравниваем через [Dates.startOfDay].
     */
    private val todayEntryFlow = combine(
        diaryRepository.observeEntries(),
        todayFlow
    ) { entries, today ->
        val dayStart = Dates.startOfDay(today)
        entries.firstOrNull { entry -> entry.deletedAt == null && entry.dateMillis == dayStart }
    }

    /** Дела, которые актуальны сейчас: без срока, на сегодня или с уже прошедшим сроком. */
    private val todayTasksFlow = combine(
        taskRepository.observe().retryTodayItems(),
        todayFlow
    ) { tasks, today ->
        tasks.copy(items = tasksForToday(tasks.items, today))
    }

    /** У заметок нет срока — показываем несколько последних, не приписывая им дату «сегодня». */
    private val todayNotesFlow = notesRepository.observeAll()
        .retryTodayItems()
        .map { notes -> notes.copy(items = latestNotesForToday(notes.items)) }

    /** Срок напоминаний: за сколько дней до события показывать его на «Главной». */
    private val reminderLeadDaysFlow = reminderLeadSettings.leadDays
        .catch { emit(ReminderLeadSettings.DEFAULT_LEAD_DAYS) }
        .distinctUntilChanged()

    /** Прогноз цикла отдельным потоком: он не должен пересчитывать всю «Главную». */
    private val cycleFlow = combine(
        cycleRepository.observeDays(),
        cycleRepository.observeSettings()
    ) { days, settings ->
        // Без настроек считаем по умолчанию (28/5) — так же, как экран «Цикл».
        buildForecast(days, settings, Dates.today())
    }

    val state = combine(
        pairRepository.observe(),
        calendarRepository.observeEvents(),
        wishRepository.observeWishes(),
        giftRepository.observeGifts(),
        pokeRepository.observe()
    ) { pair, events, wishes, gifts, pokes ->
        // Желание-сюрприз партнёра не должно попадать даже в счётчик на главной.
        val myDevice = deviceIdentity.deviceId()
        val visibleWishes = wishes.filterNot { wish ->
            wish.surprise && wish.ownerDeviceId.isNotEmpty() && wish.ownerDeviceId != myDevice
        }
        val visibleGifts = gifts.filter { gift ->
            !gift.surprise || gift.status == app.vdvoem.core.domain.model.GiftStatus.GIVEN ||
                gift.ownerDeviceId == myDevice
        }
        val today = Dates.today()
        val dated = events.map { event ->
            event to Dates.nextOccurrence(event.dateMillis, event.annual, today)
        }
        // Сначала ближайшее сегодняшнее/будущее; если таких нет — самое свежее прошедшее,
        // чтобы виджет не показывал отрицательные дни вроде «-1 день».
        val upcoming = dated.filter { (_, date) -> !date.isBefore(today) }
            .minByOrNull { (_, date) -> date }
        val latestPast = dated.maxByOrNull { (_, date) -> date }
        DashboardUiState(
            pair = pair,
            events = events.sortedBy { it.dateMillis },
            nextEvent = (upcoming ?: latestPast)?.first,
            // Дни рождения из профиля пары — тоже события: иначе их приходилось
            // заводить в календаре руками, а теперь они появляются там сами.
            eventCount = events.size +
                pair?.birthdays().orEmpty().size,
            wishCount = visibleWishes.size,
            giftCount = visibleGifts.size,
            lastPoke = pokes.firstOrNull(),
            pokes = pokes
        )
    }.combine(cycleFlow) { dashboard, cycle ->
        dashboard.copy(cycleStats = cycle)
    }.combine(todayStateFlow) { dashboard, (today, lessons) ->
        dashboard.copy(today = today, todayLessons = lessons)
    }.combine(todayRemindersFlow) { dashboard, reminders ->
        dashboard.copy(todayReminders = reminders)
    }.combine(todayEntryFlow) { dashboard, entry ->
        dashboard.copy(todayEntry = entry)
    }.combine(todayTasksFlow) { dashboard, tasks ->
        dashboard.copy(todayTasks = tasks.items, todayTasksLoadFailed = tasks.loadFailed)
    }.combine(todayNotesFlow) { dashboard, notes ->
        dashboard.copy(todayNotes = notes.items, todayNotesLoadFailed = notes.loadFailed)
    }.combine(taskError) { dashboard, error ->
        dashboard.copy(taskError = error)
    }.combine(reminderLeadDaysFlow) { dashboard, leadDays ->
        // Срок берём из настроек напоминаний календаря: за столько дней до события
        // показываем его на «Главной» и зажигаем точку на кнопке «Сегодня».
        val today = dashboard.today
        val limit = leadDays.toLong()
        val events = dashboard.events.mapNotNull { event ->
            val days = Dates.daysUntil(Dates.nextOccurrence(event.dateMillis, event.annual, today), today)
            if (days in 0..limit) TodayEvent(event.title, days) else null
        }
        // Дни рождения живут в профиле пары, но в календаре показываются как события,
        // поэтому и в «Сегодня» они идут той же строкой — иначе экраны расходятся.
        val birthdays = dashboard.pair
            ?.birthdays()
            .orEmpty()
            .mapNotNull { birthday ->
            val days = Dates.daysUntil(birthday.upcomingDate(today), today)
            if (days in 0..limit) TodayEvent(birthday.name, days, isBirthday = true) else null
        }
        dashboard.copy(
            upcomingEvents = (events + birthdays).sortedWith(
                compareBy({ it.daysUntil }, { it.title })
            )
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState()
    )

    /** Отметить напоминание выполненным прямо из шторки «Сегодня». */
    fun setReminderDone(id: String) {
        viewModelScope.launch { diaryReminderRepository.setDone(id, true) }
    }

    /** Отметить общее дело выполненным или вернуть его в активные прямо из шторки. */
    fun toggleTask(task: SharedTask) {
        viewModelScope.launch {
            try {
                taskRepository.save(task.withCompletion(!task.isCompleted, System.currentTimeMillis()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                taskError.value = R.string.dashboard_today_task_error
            }
        }
    }

    fun dismissTaskError() {
        taskError.value = null
    }

    fun savePair(
        nameA: String,
        nameB: String,
        sinceMillis: Long,
        birthdayA: Long?,
        birthdayB: Long?
    ) {
        val first = nameA.trim().ifEmpty { "Я" }
        val second = nameB.trim().ifEmpty { "Партнёр" }
        viewModelScope.launch {
            val existing = pairRepository.current()
            pairRepository.save(
                Pair(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    nameA = first,
                    nameB = second,
                    sinceMillis = sinceMillis,
                    birthdayA = birthdayA,
                    birthdayB = birthdayB
                )
            )
        }
    }
}

internal fun tasksForToday(tasks: List<SharedTask>, today: LocalDate): List<SharedTask> =
    tasks.asSequence()
        .filter { task ->
            !task.isCompleted && task.deletedAt == null &&
                (task.dueAt?.let { Dates.toLocalDate(it) <= today } ?: true)
        }
        .sortedWith(
            compareBy<SharedTask> { task -> task.dueAt?.let(Dates::toLocalDate) ?: LocalDate.MAX }
                .thenBy { it.createdAt }
        )
        .toList()

internal fun latestNotesForToday(notes: List<Note>): List<Note> =
    notes.sortedByDescending { it.updatedAt }.take(TODAY_NOTES_LIMIT)

private const val TODAY_NOTES_LIMIT = 3
