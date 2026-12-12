package app.vdvoem.core.domain.cycle

import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CyclePeriod
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.ChronoUnit
import app.vdvoem.core.domain.time.minusDays
import app.vdvoem.core.domain.time.plusDays
import kotlinx.datetime.LocalDate

/** Фаза цикла на сегодня. */
enum class CyclePhase { PERIOD, FOLLICULAR, OVULATION, LUTEAL }

/** Источник оценки: 1–2 наблюдения дают предварительную, от 3 — оценку по истории. */
enum class CycleEstimateSource { NONE, SETTINGS, HISTORY_PRELIMINARY, HISTORY }

/**
 * Прогноз по подтверждённым датам. Неизвестные длины равны 0 для совместимости,
 * неизвестные даты — null. Оценки никогда не превращаются в фактические записи.
 */
data class CycleStats(
    /** 1..N, день текущего цикла. Без данных — 1. */
    val currentDay: Int,
    val phase: CyclePhase,
    val lastPeriodStart: LocalDate?,
    val nextPeriodStart: LocalDate?,
    val daysUntilNextPeriod: Long?,
    val ovulationDate: LocalDate?,
    /** Окно ±2 дня от овуляции. */
    val fertileStart: LocalDate?,
    val fertileEnd: LocalDate?,
    /** Все известные интервалы между началами, старые → новые; оценка по последним 6. */
    val lengths: List<Int>,
    /** Медианная оценка, историческое имя сохранено для совместимости. */
    val averageLength: Int,
    val shortestLength: Int,
    val longestLength: Int,
    val periodLength: Int,
    /** Всегда false: отсутствие записи не доказывает медицинскую задержку. */
    val isLate: Boolean,
    val cycleEstimateSource: CycleEstimateSource = CycleEstimateSource.NONE,
    val periodEstimateSource: CycleEstimateSource = CycleEstimateSource.NONE,
    /** Разброс последних 6 интервалов превышает 7 дней. */
    val irregular: Boolean = false,
    /** Оценочная дата прошла; календарь не переносит её автоматически вперёд. */
    val expectedDatePassed: Boolean = false,
    /** Действующая история, включая legacy с неизвестным окончанием. */
    val periods: List<CyclePeriod> = emptyList()
)

/** Совместимость legacy-контрактов. Прогноз не подставляет эти значения без настроек. */
const val DEFAULT_CYCLE_LENGTH = 28
const val DEFAULT_PERIOD_LENGTH = 5

private const val HISTORY_WINDOW = 6
private const val IRREGULAR_RANGE_DAYS = 7

/** Овуляция наступает за столько дней до следующего начала месячных. */
private const val LUTEAL_PHASE_DAYS = 14

/** Ширина фертильного окна в каждую сторону от овуляции. */
private const val FERTILE_WINDOW_DAYS = 2

/**
 * Прогноз цикла — чистый Kotlin, без Android и без обращения к «сегодня» из системы
 * (дата приходит параметром, поэтому правила покрываются общими тестами).
 *
 * Длина цикла — медиана последних 6 интервалов между известными началами, даже если
 * окончания неизвестны. Длительность — медиана последних 6 явных закрытых записей,
 * обе границы включительны. Необычные значения не отбрасываются. При отсутствии
 * истории применяются только положительные действующие настройки.
 *
 * Овуляция приблизительна: от 3 интервалов, без разброса больше 7 дней, оценка цикла
 * больше 14 и длительность меньше оценки минус 14. После оценочной даты
 * следующего начала овуляция и фертильное окно не показываются.
 */
fun buildForecast(
    days: List<CycleDay>,
    settings: CycleSettings?,
    today: LocalDate = Dates.today(),
    periods: List<CyclePeriod> = emptyList()
): CycleStats {
    val records = periodRecords(days, periods, today)
    val periodDates = actualPeriodDates(days, periods, today)
    val starts = records.map { it.start }.distinct().sorted()
    val lengths = starts.zipWithNext { from, to ->
        ChronoUnit.DAYS.between(from, to).toInt()
    }
    val recentLengths = lengths.takeLast(HISTORY_WINDOW)
    val durations = records.mapNotNull { period ->
        period.endInclusive?.takeIf { it <= today }?.let { end ->
            (ChronoUnit.DAYS.between(period.start, end) + 1).toInt()
        }
    }.takeLast(HISTORY_WINDOW)

    val activeSettings = settings?.takeIf { it.deletedAt == null }
    val cycleSetting = activeSettings?.cycleLength?.takeIf { it > 0 }
    val periodSetting = activeSettings?.periodLength?.takeIf { it > 0 }
    val averageLength = recentLengths.medianOrNull() ?: cycleSetting ?: 0
    val periodLength = durations.medianOrNull() ?: periodSetting ?: 0
    val shortestLength = recentLengths.minOrNull() ?: averageLength
    val longestLength = recentLengths.maxOrNull() ?: averageLength
    val irregular = recentLengths.isNotEmpty() && longestLength - shortestLength > IRREGULAR_RANGE_DAYS
    val lastStart = starts.lastOrNull()

    val currentDay = if (lastStart == null) {
        1
    } else {
        val elapsed = ChronoUnit.DAYS.between(lastStart, today).toInt() + 1
        elapsed.coerceAtLeast(1)
    }

    // Положительная настройка может выходить за диапазон LocalDate. Значение оценки
    // сохраняем, но недоступную календарную дату не публикуем и не роняем Flow экрана.
    val nextPeriodStart = lastStart?.takeIf { averageLength > 0 }?.let { start ->
        runCatching { start.plusDays(averageLength) }.getOrNull()
    }
    val expectedDatePassed = nextPeriodStart != null && nextPeriodStart < today
    val hasOvulationEstimate = recentLengths.size >= 3 && !irregular && !expectedDatePassed &&
        averageLength > LUTEAL_PHASE_DAYS &&
        periodLength < averageLength - LUTEAL_PHASE_DAYS
    val ovulationDate = nextPeriodStart?.takeIf { hasOvulationEstimate }?.minusDays(LUTEAL_PHASE_DAYS)
    val fertileStart = ovulationDate?.minusDays(FERTILE_WINDOW_DAYS.toLong())
    val fertileEnd = ovulationDate?.plusDays(FERTILE_WINDOW_DAYS.toLong())
    val daysUntilNextPeriod = nextPeriodStart?.let { ChronoUnit.DAYS.between(today, it) }

    val phase = when {
        today in periodDates -> CyclePhase.PERIOD
        fertileStart == null || fertileEnd == null -> CyclePhase.FOLLICULAR
        today < fertileStart -> CyclePhase.FOLLICULAR
        today > fertileEnd -> CyclePhase.LUTEAL
        else -> CyclePhase.OVULATION
    }

    return CycleStats(
        currentDay = currentDay,
        phase = phase,
        lastPeriodStart = lastStart,
        nextPeriodStart = nextPeriodStart,
        daysUntilNextPeriod = daysUntilNextPeriod,
        ovulationDate = ovulationDate,
        fertileStart = fertileStart,
        fertileEnd = fertileEnd,
        lengths = lengths,
        averageLength = averageLength,
        shortestLength = shortestLength,
        longestLength = longestLength,
        periodLength = periodLength,
        isLate = false,
        cycleEstimateSource = estimateSource(recentLengths.size, cycleSetting),
        periodEstimateSource = estimateSource(durations.size, periodSetting),
        irregular = irregular,
        expectedDatePassed = expectedDatePassed,
        periods = records
    )
}

/** Чётная медиана с .5 вверх; Long защищает сложение исходных Int от переполнения. */
private fun List<Int>.medianOrNull(): Int? {
    if (isEmpty()) return null
    val sorted = sorted()
    val middle = size / 2
    return if (size % 2 == 1) sorted[middle] else {
        ((sorted[middle - 1].toLong() + sorted[middle] + 1) / 2).toInt()
    }
}

private fun estimateSource(observations: Int, setting: Int?): CycleEstimateSource = when {
    observations >= 3 -> CycleEstimateSource.HISTORY
    observations > 0 -> CycleEstimateSource.HISTORY_PRELIMINARY
    setting != null -> CycleEstimateSource.SETTINGS
    else -> CycleEstimateSource.NONE
}
