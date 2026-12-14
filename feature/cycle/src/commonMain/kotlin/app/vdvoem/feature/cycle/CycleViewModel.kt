package app.vdvoem.feature.cycle

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.cycle.CyclePhase
import app.vdvoem.core.domain.cycle.CycleStats
import app.vdvoem.core.domain.cycle.buildForecast
import app.vdvoem.core.domain.cycle.CycleEstimateSource
import app.vdvoem.core.domain.cycle.actualPeriodDates
import app.vdvoem.core.domain.cycle.isPeriodOngoing
import app.vdvoem.core.domain.cycle.validatePeriod
import app.vdvoem.core.domain.cycle.CyclePeriodValidationError
import app.vdvoem.core.domain.model.CyclePeriod
import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.model.Flow
import app.vdvoem.core.domain.repository.CycleRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.time.*
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.platform.platformLocaleLanguage
import app.vdvoem.feature.cycle.resources.*
import app.vdvoem.feature.cycle.resources.Res as R
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.StringArrayResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlin.math.roundToInt

/** Один день в сетке календаря: что показывать в кружке. */
data class CycleDayMark(
    val date: LocalDate,
    val isToday: Boolean = false,
    val isSelected: Boolean = false,
    val period: Boolean = false,
    val forecast: Boolean = false,
    val ovulation: Boolean = false,
    val fertile: Boolean = false,
    val hasRecord: Boolean = false,
    val symptoms: List<String> = emptyList()
)

/** Завершённый цикл в истории. */
data class CycleHistoryItem(
    val length: Int,
    val start: LocalDate,
    val end: LocalDate
)

/** Данные hero-карточки, уже готовые к показу. */
data class CycleHero(
    val hasData: Boolean = false,
    val periodToday: Boolean = false,
    val cycleDay: Int = 0,
    val daysUntilPeriod: Long? = null,
    val isLate: Boolean = false,
    val phase: CyclePhase? = null,
    val previousLength: Int? = null,
    val averageLength: Int = 0,
    val periodLength: Int = 0,
    val progress: Float = 0f,
    val ovulationDate: LocalDate? = null,
    val expectedStart: LocalDate? = null,
    val estimateSource: CycleEstimateSource = CycleEstimateSource.NONE,
    val periodEstimateSource: CycleEstimateSource = CycleEstimateSource.NONE,
    val irregular: Boolean = false,
    val expectedDatePassed: Boolean = false,
    val ongoing: Boolean = false
)

/** Данные графика длины цикла. */
data class CycleChart(
    val lengths: List<Int> = emptyList(),
    val average: Int = 0,
    val shortest: Int = 0,
    val longest: Int = 0
)

/** Черновик записи дня в шторке. */
data class CycleDayDraft(
    val date: LocalDate,
    val period: Boolean = false,
    val flow: Flow = Flow.NONE,
    val symptoms: Set<String> = emptySet(),
    val mood: String = "",
    val weight: String = "",
    val note: String = "",
    val hasRecord: Boolean = false,
    val weightError: Boolean = false,
    val id: String? = null
)

/** Открытая шторка: выбор месячных или запись конкретного дня. */
sealed interface CycleSheet {
    data object Period : CycleSheet
    data class PeriodEdit(val draft: CyclePeriodDraft) : CycleSheet
    data class Settings(val draft: CycleSettingsDraft) : CycleSheet

    data class Day(val draft: CycleDayDraft) : CycleSheet
}

data class CyclePeriodDraft(
    val id: String,
    val start: String,
    val endInclusive: String = "",
    val ongoing: Boolean = true,
    val wasExisting: Boolean = false
)

data class CycleSettingsDraft(val cycleLength: String = "", val periodLength: String = "")

data class CycleUiState(
    val today: LocalDate = Dates.today(),
    val hero: CycleHero = CycleHero(),
    val month: CycleMonth = CycleMonth.now(),
    val weekOffset: Int = month.atDay(1).dayOfWeek.isoDayNumber - 1,
    val marks: Map<LocalDate, CycleDayMark> = emptyMap(),
    val history: List<CycleHistoryItem> = emptyList(),
    val chart: CycleChart = CycleChart(),
    val sheet: CycleSheet? = null,
    val isEmpty: Boolean = true,
    val periods: List<CyclePeriod> = emptyList(),
    val error: StringResource? = null
) {
    /** Число дней в показанном месяце. */
    val monthLength: Int
        get() = month.lengthOfMonth()
}

/**
 * Состояние экрана «Цикл».
 *
 * Прогноз считает домен ([buildForecast]), а ViewModel только раскладывает его по карточкам:
 * hero, календарь, история, график. Все записи идут через [CycleRepository].
 * Новые факты и параметры оценки локальны; legacy-дни сохраняют прежний общий доступ.
 */
class CycleViewModel(
    private val repository: CycleRepository,
    private val pairRepository: PairRepository,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val month = MutableStateFlow(CycleMonth.now())
    private val sheet = MutableStateFlow(restoreSheet())
    private val error = MutableStateFlow(restoreCycleError(savedStateHandle["cycle.sheet.error"]))
    private val _state = MutableStateFlow(CycleUiState(sheet = sheet.value, error = error.value))

    val state: StateFlow<CycleUiState> = _state.asStateFlow()

    private var lastDays: List<CycleDay> = emptyList()
    private var daysLoaded = false
    private var lastSettings: CycleSettings? = null
    private var lastPeriods: List<CyclePeriod> = emptyList()
    private var periodsLoaded = false
    private var saving = false
    private var selectedDate: LocalDate? = restoreDay()?.draft?.date

    private val datedDays = combine(repository.observeDays(), flow {
        while (true) {
            emit(Dates.today())
            delay(30_000)
        }
    }) { days, _ -> days }

    init {
        viewModelScope.launch {
            combine(
                datedDays.onEach { days ->
                    lastDays = days.filter { it.deletedAt == null }
                    daysLoaded = true
                },
                combine(repository.observeForecastSettings(), repository.observePeriods()) { settings, periods ->
                    lastPeriods = periods
                    periodsLoaded = true
                    settings
                },
                month,
                sheet,
                error
            ) { days, settings, visibleMonth, openedSheet, saveError ->
                val active = days.filter { it.deletedAt == null }
                lastSettings = settings
                buildState(active, settings, visibleMonth, openedSheet).copy(error = saveError)
            }.collect { _state.value = it }
        }
    }

    fun previousMonth() {
        month.value = month.value.minusMonths(1)
    }

    fun nextMonth() {
        month.value = month.value.plusMonths(1)
    }

    fun openPeriodSheet() {
        setSheet(CycleSheet.Period)
    }

    /** Шторка симптомов всегда открывается на сегодняшнем дне. */
    fun openSymptoms() {
        openDay(Dates.today())
    }

    fun openDay(date: LocalDate) {
        selectedDate = date
        val record = lastDays.filter { Dates.toLocalDate(it.dateMillis) == date }
            .maxWithOrNull(compareBy<CycleDay> { it.updatedAt }.thenBy { it.id })
        setSheet(CycleSheet.Day(
            CycleDayDraft(
                date = date,
                period = record?.period == true,
                flow = record?.flow ?: Flow.NONE,
                symptoms = record?.symptoms?.toSet().orEmpty(),
                mood = record?.mood.orEmpty(),
                weight = record?.weight?.let(::formatWeight).orEmpty(),
                note = record?.note.orEmpty(),
                hasRecord = record != null,
                id = record?.id
            )
        ))
    }

    fun dismissSheet() {
        setSheet(when (sheet.value) {
            CycleSheet.Period, is CycleSheet.PeriodEdit -> restoreDay()
            else -> null
        })
    }

    fun updateDraft(transform: (CycleDayDraft) -> CycleDayDraft) {
        val current = sheet.value as? CycleSheet.Day ?: return
        setSheet(CycleSheet.Day(transform(current.draft)))
    }

    fun saveDraft() {
        val draft = (sheet.value as? CycleSheet.Day)?.draft ?: return
        if (draft.date > Dates.today()) {
            setError(R.string.cycle_error_future)
            return
        }
        if ((draft.hasRecord || draft.id != null) && !daysLoaded) {
            setError(R.string.cycle_error_loading)
            return
        }
        val existing = existingDay(draft)
        if ((draft.hasRecord || draft.id != null) && existing == null) {
            setError(R.string.cycle_error_missing)
            return
        }
        val flow = draft.flow
        val weightText = draft.weight.trim()
        val weight = weightText.replace(',', '.').toFloatOrNull()
        if (weightText.isNotEmpty() && (weight == null || !weight.isFinite() || weight !in 20f..300f)) {
            updateDraft { it.copy(weightError = true) }
            return
        }
        write {
            if (!daysLoaded) {
                setError(R.string.cycle_error_loading)
                return@write false
            }
            val record = CycleDay(
                id = draft.id ?: existing?.id ?: randomUuid(),
                pairId = pairIdFor(existing),
                dateMillis = Dates.startOfDay(draft.date),
                period = draft.period,
                flow = flow,
                symptoms = draft.symptoms.toList().sorted(),
                mood = draft.mood,
                weight = weight,
                note = draft.note.trim(),
                updatedAt = nextTimestamp(existing?.updatedAt)
            )
            when {
                !record.isEmptyRecord() -> {
                    repository.saveDay(record)
                    lastDays = lastDays.filterNot { it.id == record.id } + record
                }
                existing != null -> repository.saveDay(existing.tombstone())
            }
        }
    }

    fun clearDay() {
        val draft = (sheet.value as? CycleSheet.Day)?.draft ?: return
        if (!daysLoaded) {
            setError(R.string.cycle_error_loading)
            return
        }
        val existing = existingDay(draft)
        if ((draft.hasRecord || draft.id != null) && existing == null) {
            setError(R.string.cycle_error_missing)
            return
        }
        write {
            if (existing != null) {
                // Deleting daily symptoms must not remove a retained legacy period fact.
                if (existing.period) repository.saveDay(existing.copy(
                    flow = Flow.NONE, symptoms = emptyList(), mood = "", weight = null, note = "",
                    updatedAt = nextTimestamp(existing.updatedAt)
                )) else repository.saveDay(existing.tombstone())
            }
        }
    }

    fun startPeriodToday() {
        startPeriod(Dates.today())
    }

    /** Дата из DatePicker приходит полуночью UTC. */
    fun startPeriodAt(pickerMillis: Long) {
        openNewPeriod(Dates.toLocalDate(Dates.fromPickerMillis(pickerMillis)))
    }

    fun endPeriodToday() {
        val period = effectivePeriods().lastOrNull()?.takeIf { it.endInclusive == null }
        if (period == null) {
            setError(R.string.cycle_error_missing)
            return
        }
        setSheet(CycleSheet.PeriodEdit(CyclePeriodDraft(
            id = period.id, start = period.start.toString(),
            endInclusive = Dates.today().toString(), ongoing = false, wasExisting = true
        )))
    }

    private fun startPeriod(date: LocalDate) {
        if (saving) return
        openNewPeriod(date)
        savePeriodDraft()
    }

    fun openNewPeriod() = openNewPeriod(selectedDate?.takeIf { it <= Dates.today() } ?: Dates.today())

    private fun openNewPeriod(date: LocalDate) {
        val existing = effectivePeriods().firstOrNull { it.start == date }
        setSheet(CycleSheet.PeriodEdit(CyclePeriodDraft(
            id = existing?.id ?: randomUuid(), start = date.toString(),
            endInclusive = existing?.endInclusive?.toString().orEmpty(), ongoing = existing?.endInclusive == null,
            wasExisting = existing != null
        )))
    }

    fun editPeriod(id: String) {
        val period = effectivePeriods().firstOrNull { it.id == id } ?: return
        setSheet(CycleSheet.PeriodEdit(CyclePeriodDraft(
            id = id, start = period.start.toString(),
            endInclusive = period.endInclusive?.toString().orEmpty(), ongoing = period.endInclusive == null,
            wasExisting = true
        )))
    }

    fun updatePeriodDraft(transform: (CyclePeriodDraft) -> CyclePeriodDraft) {
        val current = sheet.value as? CycleSheet.PeriodEdit ?: return
        setSheet(CycleSheet.PeriodEdit(transform(current.draft)))
    }

    fun savePeriodDraft() {
        val draft = (sheet.value as? CycleSheet.PeriodEdit)?.draft ?: return
        val start = runCatching { LocalDate.parse(draft.start.trim()) }.getOrNull()
        val end = if (draft.ongoing) null else runCatching { LocalDate.parse(draft.endInclusive.trim()) }.getOrNull()
        if (start == null || (!draft.ongoing && end == null) || (end != null && end < start)) {
            setError(R.string.cycle_error_dates)
            return
        }
        if (start > Dates.today() || (end != null && end > Dates.today())) {
            setError(R.string.cycle_error_future)
            return
        }
        write {
            if (!daysLoaded || !periodsLoaded) {
                setError(R.string.cycle_error_loading)
                return@write false
            }
            val existing = effectivePeriods().firstOrNull { it.id == draft.id }
            if (draft.wasExisting && existing == null) {
                setError(R.string.cycle_error_missing)
                return@write false
            }
            val record = CyclePeriod(draft.id, existing?.pairId ?: pairIdFor(null), start, end,
                updatedAt = nextTimestamp(existing?.updatedAt))
            if (CyclePeriodValidationError.OVERLAP in validatePeriod(
                    start, end, lastDays, lastPeriods, Dates.today(), draft.id
                )) {
                setError(R.string.cycle_error_overlap)
                return@write false
            }
            repository.savePeriod(record)
            lastPeriods = lastPeriods.filterNot { it.id == record.id } + record
            true
        }
    }

    fun deletePeriodDraft() {
        val draft = (sheet.value as? CycleSheet.PeriodEdit)?.draft ?: return
        write {
            if (!daysLoaded || !periodsLoaded) {
                setError(R.string.cycle_error_loading)
                return@write false
            }
            val existing = effectivePeriods().firstOrNull { it.id == draft.id }
            if (existing == null) {
                setError(R.string.cycle_error_missing)
                return@write false
            }
            val now = nextTimestamp(existing.updatedAt)
            val deleted = existing.copy(updatedAt = now, deletedAt = now)
            repository.savePeriod(deleted)
            lastPeriods = lastPeriods.filterNot { it.id == deleted.id } + deleted
            true
        }
    }

    fun openSettings() {
        setSheet(CycleSheet.Settings(CycleSettingsDraft(
            cycleLength = lastSettings?.cycleLength?.takeIf { it > 0 }?.toString().orEmpty(),
            periodLength = lastSettings?.periodLength?.takeIf { it > 0 }?.toString().orEmpty()
        )))
    }

    fun updateSettingsDraft(transform: (CycleSettingsDraft) -> CycleSettingsDraft) {
        val current = sheet.value as? CycleSheet.Settings ?: return
        setSheet(CycleSheet.Settings(transform(current.draft)))
    }

    fun saveSettingsDraft() {
        val draft = (sheet.value as? CycleSheet.Settings)?.draft ?: return
        val cycle = if (draft.cycleLength.isBlank()) 0 else draft.cycleLength.toIntOrNull()
        val period = if (draft.periodLength.isBlank()) 0 else draft.periodLength.toIntOrNull()
        if (cycle == null || period == null || cycle < 0 || period < 0 ||
            (draft.cycleLength.isNotBlank() && cycle == 0) || (draft.periodLength.isNotBlank() && period == 0)) {
            setError(R.string.cycle_error_dates)
            return
        }
        write {
            if (!periodsLoaded) {
                setError(R.string.cycle_error_loading)
                return@write false
            }
            val pairId = pairIdFor(null)
            repository.saveForecastSettings(CycleSettings(lastSettings?.id ?: pairId, pairId, cycle, period,
                updatedAt = nextTimestamp(lastSettings?.updatedAt)))
        }
    }

    private fun effectivePeriods(): List<CyclePeriod> =
        buildForecast(lastDays, lastSettings, Dates.today(), lastPeriods).periods

    private suspend fun pairIdFor(existing: CycleDay?): String =
        existing?.pairId?.takeIf { it.isNotBlank() }
            ?: pairRepository.getOrCreateLocal().id

    private fun write(block: suspend () -> Any?) {
        if (saving) return
        saving = true
        val submitted = sheet.value
        viewModelScope.launch {
            try {
                if (block() != false && sheet.value === submitted) dismissSheet()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (sheet.value === submitted) setError(R.string.cycle_error_save)
            } finally {
                saving = false
            }
        }
    }

    private fun existingDay(draft: CycleDayDraft): CycleDay? = lastDays.firstOrNull { day ->
        Dates.toLocalDate(day.dateMillis) == draft.date && (draft.id == null || day.id == draft.id)
    }

    private fun setError(message: StringResource) {
        savedStateHandle["cycle.sheet.error"] = cycleErrorKey(message)
        error.value = message
        _state.value = _state.value.copy(error = message)
    }

    private fun restoreSheet(): CycleSheet? = when (savedStateHandle.get<String>("cycle.sheet.type")) {
        "period" -> CycleSheet.Period
        "period-edit" -> savedStateHandle.get<String>("cycle.sheet.periodId")?.let { id ->
            CycleSheet.PeriodEdit(CyclePeriodDraft(
                id, savedStateHandle["cycle.sheet.start"] ?: "",
                savedStateHandle["cycle.sheet.end"] ?: "", savedStateHandle["cycle.sheet.ongoing"] ?: true,
                savedStateHandle["cycle.sheet.wasExisting"] ?: false
            ))
        }
        "settings" -> CycleSheet.Settings(CycleSettingsDraft(
            savedStateHandle["cycle.sheet.cycleLength"] ?: "",
            savedStateHandle["cycle.sheet.periodLength"] ?: ""
        ))
        "day" -> restoreDay()
        else -> null
    }

    private fun restoreDay(): CycleSheet.Day? =
        savedStateHandle.get<Long>("cycle.sheet.date")?.let { epochDay ->
            CycleSheet.Day(CycleDayDraft(
                date = LocalDate.fromEpochDays(epochDay.toInt()),
                period = savedStateHandle["cycle.sheet.period"] ?: false,
                flow = savedStateHandle.get<String>("cycle.sheet.flow")
                    ?.let { name -> Flow.entries.firstOrNull { it.name == name } } ?: Flow.NONE,
                symptoms = savedStateHandle.get<ArrayList<String>>("cycle.sheet.symptoms")?.toSet().orEmpty(),
                mood = savedStateHandle["cycle.sheet.mood"] ?: "",
                weight = savedStateHandle["cycle.sheet.weight"] ?: "",
                note = savedStateHandle["cycle.sheet.note"] ?: "",
                hasRecord = savedStateHandle["cycle.sheet.hasRecord"] ?: false,
                weightError = savedStateHandle["cycle.sheet.weightError"] ?: false,
                id = savedStateHandle["cycle.sheet.id"]
            ))
        }

    private fun setSheet(value: CycleSheet?) {
        // При переходе к периоду сохраняем день под его собственными ключами до возврата.
        val day = when (value) {
            CycleSheet.Period, is CycleSheet.PeriodEdit -> restoreDay()
            is CycleSheet.Day -> value
            else -> null
        }
        savedStateHandle.keys().filter { it.startsWith("cycle.sheet.") }
            .forEach { savedStateHandle.remove<Any?>(it) }
        when (value) {
            CycleSheet.Period -> savedStateHandle["cycle.sheet.type"] = "period"
            is CycleSheet.PeriodEdit -> {
                savedStateHandle["cycle.sheet.type"] = "period-edit"
                savedStateHandle["cycle.sheet.periodId"] = value.draft.id
                savedStateHandle["cycle.sheet.start"] = value.draft.start
                savedStateHandle["cycle.sheet.end"] = value.draft.endInclusive
                savedStateHandle["cycle.sheet.ongoing"] = value.draft.ongoing
                savedStateHandle["cycle.sheet.wasExisting"] = value.draft.wasExisting
            }
            is CycleSheet.Settings -> {
                savedStateHandle["cycle.sheet.type"] = "settings"
                savedStateHandle["cycle.sheet.cycleLength"] = value.draft.cycleLength
                savedStateHandle["cycle.sheet.periodLength"] = value.draft.periodLength
            }
            is CycleSheet.Day -> savedStateHandle["cycle.sheet.type"] = "day"
            null -> Unit
        }
        day?.draft?.let { draft ->
            savedStateHandle["cycle.sheet.date"] = draft.date.toEpochDays().toLong()
            savedStateHandle["cycle.sheet.id"] = draft.id
            savedStateHandle["cycle.sheet.period"] = draft.period
            savedStateHandle["cycle.sheet.flow"] = draft.flow.name
            savedStateHandle["cycle.sheet.symptoms"] = ArrayList(draft.symptoms)
            savedStateHandle["cycle.sheet.mood"] = draft.mood
            savedStateHandle["cycle.sheet.weight"] = draft.weight
            savedStateHandle["cycle.sheet.note"] = draft.note
            savedStateHandle["cycle.sheet.hasRecord"] = draft.hasRecord
            savedStateHandle["cycle.sheet.weightError"] = draft.weightError
        }
        error.value = null
        sheet.value = value
        _state.value = _state.value.copy(
            sheet = value, error = null,
            marks = _state.value.marks.mapValues { (date, mark) -> mark.copy(isSelected = date == selectedDate) }
        )
    }

    private fun buildState(
        days: List<CycleDay>,
        settings: CycleSettings?,
        visibleMonth: CycleMonth,
        openedSheet: CycleSheet?
    ): CycleUiState {
        val today = Dates.today()
        val stats = buildForecast(days, settings, today, lastPeriods)
        val hasPeriod = stats.lastPeriodStart != null
        val periodToday = today in actualPeriodDates(days, lastPeriods, today)
        val average = stats.averageLength
        val cycleDay = if (hasPeriod) stats.currentDay else 0
        val hero = CycleHero(
            hasData = hasPeriod,
            periodToday = periodToday,
            cycleDay = cycleDay,
            daysUntilPeriod = stats.daysUntilNextPeriod,
            isLate = false,
            phase = stats.phase.takeIf { periodToday || stats.ovulationDate != null },
            previousLength = stats.lengths.lastOrNull(),
            averageLength = average,
            periodLength = stats.periodLength,
            progress = if (average > 0) (cycleDay.toFloat() / average).coerceIn(0f, 1f) else 0f,
            ovulationDate = stats.ovulationDate,
            expectedStart = stats.nextPeriodStart,
            estimateSource = stats.cycleEstimateSource,
            periodEstimateSource = stats.periodEstimateSource,
            irregular = stats.irregular,
            expectedDatePassed = stats.expectedDatePassed,
            ongoing = stats.periods.lastOrNull()?.let { isPeriodOngoing(it, stats.periods, today) } == true
        )
        return CycleUiState(
            today = today,
            hero = hero,
            month = visibleMonth,
            weekOffset = visibleMonth.atDay(1).dayOfWeek.isoDayNumber - 1,
            marks = buildMarks(days, stats, visibleMonth, today),
            history = stats.periods.map { it.start }.distinct().sorted().zipWithNext { from, to ->
                CycleHistoryItem(Dates.daysUntil(to, from).toInt(), from, to.minusDays(1))
            }.asReversed(),
            chart = CycleChart(
                lengths = stats.lengths,
                average = average,
                shortest = stats.shortestLength,
                longest = stats.longestLength
            ),
            sheet = openedSheet,
            isEmpty = !hasPeriod,
            periods = stats.periods.asReversed()
        )
    }

    private fun buildMarks(
        days: List<CycleDay>,
        stats: CycleStats?,
        visibleMonth: CycleMonth,
        today: LocalDate
    ): Map<LocalDate, CycleDayMark> {
        val byDate = days.sortedWith(compareBy<CycleDay> { it.updatedAt }.thenBy { it.id })
            .associateBy { Dates.toLocalDate(it.dateMillis) }
        val actualDates = actualPeriodDates(days, lastPeriods, today)
        val forecast = HashSet<LocalDate>()
        val nextStart = stats?.nextPeriodStart
        val periodLength = stats?.periodLength ?: 0
        if (nextStart != null) {
            // Mark the expected start even when the duration is unknown; clip to visible month.
            for (dayOfMonth in 1..visibleMonth.lengthOfMonth()) {
                val date = visibleMonth.atDay(dayOfMonth)
                val offset = Dates.daysUntil(date, nextStart)
                if (offset >= 0 && offset < periodLength.coerceAtLeast(1)) forecast += date
            }
        }
        val fertile = HashSet<LocalDate>()
        val fertileStart: LocalDate? = stats?.fertileStart
        val fertileEnd: LocalDate? = stats?.fertileEnd
        if (fertileStart != null && fertileEnd != null) {
            var cursor: LocalDate = fertileStart
            while (!cursor.isAfter(fertileEnd)) {
                fertile += cursor
                cursor = cursor.plusDays(1)
            }
        }
        val ovulation = stats?.ovulationDate
        val result = LinkedHashMap<LocalDate, CycleDayMark>()
        for (dayOfMonth in 1..visibleMonth.lengthOfMonth()) {
            val date = visibleMonth.atDay(dayOfMonth)
            val record = byDate[date]
            result[date] = CycleDayMark(
                date = date,
                isToday = date == today,
                isSelected = date == selectedDate,
                period = date in actualDates,
                forecast = forecast.contains(date) && date !in actualDates,
                ovulation = ovulation != null && ovulation == date,
                fertile = fertile.contains(date),
                hasRecord = date in actualDates || record?.hasAnyContent() == true,
                symptoms = record?.symptoms.orEmpty()
            )
        }
        return result
    }

    private fun CycleDay.hasAnyContent(): Boolean =
        period || flow != Flow.NONE || symptoms.isNotEmpty() ||
            mood.isNotBlank() || weight != null || note.isNotBlank()

    private fun CycleDay.isEmptyRecord(): Boolean = !hasAnyContent()

    private fun nextTimestamp(previous: Long?): Long = maxOf(currentTimeMillis(), (previous ?: 0L) + 1)

    private fun CycleDay.tombstone(): CycleDay {
        val now = nextTimestamp(updatedAt)
        return copy(updatedAt = now, deletedAt = now)
    }

    private fun formatWeight(value: Float): String {
        val tenths = (value * 10).roundToInt()
        val separator = if (platformLocaleLanguage() == "ru") ',' else '.'
        return "${tenths / 10}$separator${tenths % 10}"
    }
}

private fun cycleErrorKey(message: StringResource): String = when (message) {
    R.string.cycle_error_loading -> "loading"
    R.string.cycle_error_missing -> "missing"
    R.string.cycle_error_dates -> "dates"
    R.string.cycle_error_future -> "future"
    R.string.cycle_error_overlap -> "overlap"
    else -> "save"
}

private fun restoreCycleError(value: Any?): StringResource? = when (value) {
    "loading" -> R.string.cycle_error_loading
    "missing" -> R.string.cycle_error_missing
    "dates" -> R.string.cycle_error_dates
    "future" -> R.string.cycle_error_future
    "overlap" -> R.string.cycle_error_overlap
    "save" -> R.string.cycle_error_save
    else -> null
}

/** Фаза → подписи для карточек советов. */
internal fun tipsFor(phase: CyclePhase?): Pair<StringArrayResource, StringArrayResource>? = when (phase) {
    CyclePhase.PERIOD -> R.array.cycle_tips_period to R.array.cycle_tips_period_text
    CyclePhase.FOLLICULAR -> R.array.cycle_tips_follicular to R.array.cycle_tips_follicular_text
    CyclePhase.OVULATION -> R.array.cycle_tips_ovulation to R.array.cycle_tips_ovulation_text
    CyclePhase.LUTEAL -> R.array.cycle_tips_luteal to R.array.cycle_tips_luteal_text
    null -> null
}
