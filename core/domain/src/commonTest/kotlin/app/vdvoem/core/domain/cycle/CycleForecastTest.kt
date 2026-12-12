package app.vdvoem.core.domain.cycle

import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CyclePeriod
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.minusDays
import app.vdvoem.core.domain.time.plusDays
import kotlin.test.Test
import kotlinx.datetime.LocalDate
import app.vdvoem.core.domain.time.of
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Правила прогноза цикла: начала, медианная оценка, факты и ограничение овуляции.
 * Даты передаются явно, поэтому тест не зависит от системных часов.
 */
class CycleForecastTest {

    private val pairId = "pair-1"

    private fun day(
        date: LocalDate,
        period: Boolean = false,
        symptoms: List<String> = emptyList(),
        mood: String = "",
        deletedAt: Long? = null
    ) = CycleDay(
        id = date.toString(),
        pairId = pairId,
        dateMillis = Dates.startOfDay(date),
        period = period,
        symptoms = symptoms,
        mood = mood,
        deletedAt = deletedAt
    )

    private fun period(from: LocalDate, days: Int): List<CycleDay> =
        (0 until days).map { day(from.plusDays(it.toLong()), period = true) }

    private fun settings(cycleLength: Int, periodLength: Int = 5) = CycleSettings(
        id = pairId,
        pairId = pairId,
        cycleLength = cycleLength,
        periodLength = periodLength
    )

    @Test
    fun `empty data returns neutral forecast`() {
        val stats = buildForecast(emptyList(), null, LocalDate.of(2026, 3, 10))

        assertEquals(1, stats.currentDay)
        assertEquals(CyclePhase.FOLLICULAR, stats.phase)
        assertNull(stats.lastPeriodStart)
        assertNull(stats.nextPeriodStart)
        assertNull(stats.daysUntilNextPeriod)
        assertNull(stats.ovulationDate)
        assertNull(stats.fertileStart)
        assertNull(stats.fertileEnd)
        assertEquals(emptyList(), stats.lengths)
        assertEquals(0, stats.averageLength)
        assertEquals(0, stats.shortestLength)
        assertEquals(0, stats.longestLength)
        assertEquals(0, stats.periodLength)
        assertEquals(CycleEstimateSource.NONE, stats.cycleEstimateSource)
        assertEquals(CycleEstimateSource.NONE, stats.periodEstimateSource)
        assertEquals(emptyList(), stats.periods)
        assertFalse(stats.isLate)
    }

    @Test
    fun `cycle starts where the previous day was not a period day`() {
        val days = period(LocalDate.of(2026, 8, 1), 4) + period(LocalDate.of(2026, 8, 30), 3)

        val stats = buildForecast(days, settings(cycleLength = 28), LocalDate.of(2026, 9, 10))

        assertEquals(LocalDate.of(2026, 8, 30), stats.lastPeriodStart)
        assertEquals(listOf(29), stats.lengths)
        assertEquals(12, stats.currentDay) // 30 августа — 1-й день, 10 сентября — 12-й
    }

    @Test
    fun `continuous period run gives exactly one start`() {
        val days = period(LocalDate.of(2026, 5, 3), 6)

        val stats = buildForecast(days, null, LocalDate.of(2026, 5, 6))

        assertEquals(LocalDate.of(2026, 5, 3), stats.lastPeriodStart)
        assertEquals(emptyList(), stats.lengths)
        assertEquals(4, stats.currentDay)
        assertEquals(CyclePhase.PERIOD, stats.phase)
    }

    @Test
    fun `gap of two days splits cycles`() {
        val days = period(LocalDate.of(2026, 4, 1), 2) + period(LocalDate.of(2026, 4, 4), 2)

        val stats = buildForecast(days, settings(cycleLength = 20), LocalDate.of(2026, 4, 5))

        assertEquals(LocalDate.of(2026, 4, 4), stats.lastPeriodStart)
        assertEquals(listOf(3), stats.lengths)
    }

    @Test
    fun `two intervals give a preliminary median estimate`() {
        // Циклы: 1 января → 31 января (30 дней), 31 января → 26 февраля (26 дней).
        val days = period(LocalDate.of(2026, 1, 1), 3) +
            period(LocalDate.of(2026, 1, 31), 3) +
            period(LocalDate.of(2026, 2, 26), 3)

        val stats = buildForecast(days, settings(cycleLength = 35), LocalDate.of(2026, 3, 5))

        assertEquals(listOf(30, 26), stats.lengths)
        assertEquals(28, stats.averageLength)
        assertEquals(CycleEstimateSource.HISTORY_PRELIMINARY, stats.cycleEstimateSource)
        assertEquals(26, stats.shortestLength)
        assertEquals(30, stats.longestLength)
        assertEquals(LocalDate.of(2026, 2, 26), stats.lastPeriodStart)
        assertEquals(LocalDate.of(2026, 3, 26), stats.nextPeriodStart)
        assertEquals(21L, stats.daysUntilNextPeriod)
        assertEquals(8, stats.currentDay)
    }

    @Test
    fun `single cycle falls back to settings length`() {
        val days = period(LocalDate.of(2026, 3, 1), 4)

        val stats = buildForecast(days, settings(cycleLength = 26, periodLength = 4), LocalDate.of(2026, 3, 10))

        assertEquals(emptyList(), stats.lengths)
        assertEquals(26, stats.averageLength)
        assertEquals(26, stats.shortestLength)
        assertEquals(26, stats.longestLength)
        assertEquals(4, stats.periodLength)
        assertEquals(LocalDate.of(2026, 3, 27), stats.nextPeriodStart)
        assertEquals(10, stats.currentDay)
    }

    @Test
    fun `ovulation with three regular intervals is fourteen days before the next start`() {
        val days = listOf(
            LocalDate(2025, 12, 7), LocalDate(2026, 1, 4),
            LocalDate(2026, 2, 1), LocalDate(2026, 3, 1)
        ).flatMap { period(it, 5) }
        val settings = settings(cycleLength = 28, periodLength = 5)

        val ovulationDay = buildForecast(days, settings, LocalDate.of(2026, 3, 15))
        val beforeWindow = buildForecast(days, settings, LocalDate.of(2026, 3, 12))
        val afterWindow = buildForecast(days, settings, LocalDate.of(2026, 3, 18))

        val nextStart = LocalDate.of(2026, 3, 29)
        assertEquals(nextStart, ovulationDay.nextPeriodStart)
        assertEquals(nextStart.minusDays(14), ovulationDay.ovulationDate)
        assertEquals(LocalDate.of(2026, 3, 15), ovulationDay.ovulationDate)
        assertEquals(LocalDate.of(2026, 3, 13), ovulationDay.fertileStart)
        assertEquals(LocalDate.of(2026, 3, 17), ovulationDay.fertileEnd)

        assertEquals(CyclePhase.OVULATION, ovulationDay.phase)
        assertEquals(CyclePhase.FOLLICULAR, beforeWindow.phase)
        assertEquals(CyclePhase.LUTEAL, afterWindow.phase)
    }

    @Test
    fun `period phase wins over forecast phase`() {
        val days = period(LocalDate.of(2026, 3, 1), 5)

        val stats = buildForecast(days, settings(cycleLength = 28), LocalDate.of(2026, 3, 3))

        assertEquals(CyclePhase.PERIOD, stats.phase)
        assertEquals(3, stats.currentDay)
    }

    @Test
    fun `passing the expected date never declares a medical delay`() {
        val days = period(LocalDate.of(2026, 1, 1), 3) +
            period(LocalDate.of(2026, 1, 29), 3) +
            period(LocalDate.of(2026, 2, 26), 3)
        val settings = settings(cycleLength = 28)

        val onTime = buildForecast(days, settings, LocalDate.of(2026, 3, 28)) // 31-й день
        val late = buildForecast(days, settings, LocalDate.of(2026, 3, 29)) // 32-й день

        assertEquals(28, onTime.averageLength)
        assertEquals(31, onTime.currentDay)
        assertFalse(onTime.isLate)
        assertEquals(32, late.currentDay)
        assertFalse(late.isLate)
        assertTrue(onTime.expectedDatePassed)
        assertTrue(late.expectedDatePassed)
    }

    @Test
    fun `new cycle resets lateness`() {
        val days = period(LocalDate.of(2026, 1, 1), 3) +
            period(LocalDate.of(2026, 1, 29), 3) +
            period(LocalDate.of(2026, 2, 26), 3) +
            period(LocalDate.of(2026, 4, 2), 3)

        val stats = buildForecast(days, settings(cycleLength = 28), LocalDate.of(2026, 4, 3))

        assertEquals(2, stats.currentDay)
        assertFalse(stats.isLate)
    }

    @Test
    fun `deleted days are ignored`() {
        val now = 1_700_000_000_000L
        val days = listOf(
            day(LocalDate.of(2026, 3, 1), period = true, deletedAt = now),
            day(LocalDate.of(2026, 3, 10), symptoms = listOf("cramps"))
        )

        val stats = buildForecast(days, settings(cycleLength = 30), LocalDate.of(2026, 3, 12))

        assertNull(stats.lastPeriodStart)
        assertNull(stats.nextPeriodStart)
        assertEquals(emptyList(), stats.lengths)
        assertEquals(30, stats.averageLength)
        assertFalse(stats.isLate)
    }

    @Test
    fun `days without period do not start a cycle`() {
        val days = listOf(
            day(LocalDate.of(2026, 3, 1), mood = "happy"),
            day(LocalDate.of(2026, 3, 2), symptoms = listOf("headache")),
            day(LocalDate.of(2026, 3, 3))
        )

        val stats = buildForecast(days, null, LocalDate.of(2026, 3, 4))

        assertNull(stats.lastPeriodStart)
        assertEquals(emptyList(), stats.lengths)
        assertEquals(CyclePhase.FOLLICULAR, stats.phase)
    }

    @Test
    fun `future start cannot supply a forecast`() {
        val days = period(LocalDate.of(2026, 8, 30), 3)

        val stats = buildForecast(days, settings(cycleLength = 28), LocalDate.of(2026, 8, 20))

        assertEquals(1, stats.currentDay)
        assertNull(stats.lastPeriodStart)
        assertNull(stats.nextPeriodStart)
        assertNull(stats.daysUntilNextPeriod)
    }

    @Test
    fun `duplicate records for the same day count once`() {
        val date = LocalDate.of(2026, 3, 1)
        val days = listOf(day(date, period = true), day(date, period = true, mood = "calm"))

        val stats = buildForecast(days, null, LocalDate.of(2026, 3, 2))

        assertEquals(LocalDate.of(2026, 3, 1), stats.lastPeriodStart)
        assertEquals(emptyList(), stats.lengths)
        assertEquals(2, stats.currentDay)
    }

    private fun records(
        intervals: List<Int>,
        start: LocalDate = LocalDate(2024, 1, 1),
        duration: Int? = null
    ): List<CyclePeriod> {
        var date = start
        return (listOf(0) + intervals).mapIndexed { index, interval ->
            date = date.plusDays(interval)
            CyclePeriod(
                id = "period-$index",
                pairId = pairId,
                start = date,
                endInclusive = duration?.let { date.plusDays(it - 1) },
                updatedAt = 0L
            )
        }
    }

    @Test
    fun `one known interval overrides settings but remains preliminary`() {
        val periods = records(listOf(28))
        val stats = buildForecast(emptyList(), settings(40), periods.last().start, periods)

        assertEquals(28, stats.averageLength)
        assertEquals(CycleEstimateSource.HISTORY_PRELIMINARY, stats.cycleEstimateSource)
        assertEquals(CycleEstimateSource.SETTINGS, stats.periodEstimateSource)
        assertNull(stats.ovulationDate)
    }

    @Test
    fun `median keeps unusual intervals without trimming and rounds half upward`() {
        val periods = records(listOf(2, 28, 29, 120))
        val stats = buildForecast(emptyList(), null, periods.last().start, periods)

        assertEquals(listOf(2, 28, 29, 120), stats.lengths)
        assertEquals(29, stats.averageLength)
        assertEquals(2, stats.shortestLength)
        assertEquals(120, stats.longestLength)
        assertTrue(stats.irregular)
        assertEquals(CycleEstimateSource.HISTORY, stats.cycleEstimateSource)
        assertNull(stats.ovulationDate)
    }

    @Test
    fun `estimate and irregularity use only the last six intervals`() {
        val periods = records(listOf(120, 28, 29, 28, 29, 28, 29))
        val stats = buildForecast(emptyList(), null, periods.last().start, periods)

        assertEquals(listOf(120, 28, 29, 28, 29, 28, 29), stats.lengths)
        assertEquals(29, stats.averageLength)
        assertEquals(28, stats.shortestLength)
        assertEquals(29, stats.longestLength)
        assertFalse(stats.irregular)
        assertEquals(periods.last().start.plusDays(15), stats.ovulationDate)
    }

    @Test
    fun `range of seven is regular and range of eight suppresses ovulation`() {
        val regular = records(listOf(28, 35, 28))
        val irregular = records(listOf(28, 36, 28))

        val regularStats = buildForecast(emptyList(), null, regular.last().start, regular)
        val irregularStats = buildForecast(emptyList(), null, irregular.last().start, irregular)

        assertFalse(regularStats.irregular)
        assertEquals(regular.last().start.plusDays(14), regularStats.ovulationDate)
        assertTrue(irregularStats.irregular)
        assertNull(irregularStats.ovulationDate)
        assertNull(irregularStats.fertileStart)
        assertNull(irregularStats.fertileEnd)
    }

    @Test
    fun `duration is inclusive and even median rounds half upward`() {
        val periods = records(listOf(28), duration = 4).toMutableList()
        periods[1] = periods[1].copy(endInclusive = periods[1].start.plusDays(4))
        val stats = buildForecast(emptyList(), settings(35, 9), periods.last().start.plusDays(4), periods)

        assertEquals(5, stats.periodLength)
        assertEquals(CycleEstimateSource.HISTORY_PRELIMINARY, stats.periodEstimateSource)
        assertEquals(CyclePhase.PERIOD, stats.phase)
    }

    @Test
    fun `duration uses the last six closed records and ignores open records`() {
        val periods = records(List(8) { 28 }).mapIndexed { index, period ->
            when (index) {
                0 -> period.copy(endInclusive = period.start.plusDays(49))
                4, 8 -> period
                else -> period.copy(endInclusive = period.start.plusDays(3))
            }
        }
        val stats = buildForecast(emptyList(), settings(28, 12), periods.last().start, periods)

        assertEquals(4, stats.periodLength)
        assertEquals(CycleEstimateSource.HISTORY, stats.periodEstimateSource)
    }

    @Test
    fun `legacy days do not prove an inclusive duration`() {
        val days = period(LocalDate(2026, 1, 1), 7)
        val unknown = buildForecast(days, null, LocalDate(2026, 1, 10))
        val fallback = buildForecast(days, settings(28, 4), LocalDate(2026, 1, 10))

        assertEquals(0, unknown.periodLength)
        assertEquals(CycleEstimateSource.NONE, unknown.periodEstimateSource)
        assertNull(unknown.periods.single().endInclusive)
        assertEquals(4, fallback.periodLength)
        assertEquals(CycleEstimateSource.SETTINGS, fallback.periodEstimateSource)
    }

    @Test
    fun `one explicitly closed day is a one day duration`() {
        val period = CyclePeriod("period", pairId, LocalDate(2026, 1, 1), LocalDate(2026, 1, 1))
        val stats = buildForecast(emptyList(), null, LocalDate(2026, 1, 2), listOf(period))

        assertEquals(1, stats.periodLength)
        assertEquals(CycleEstimateSource.HISTORY_PRELIMINARY, stats.periodEstimateSource)
        assertEquals(0, stats.averageLength)
        assertNull(stats.nextPeriodStart)
        assertEquals(CyclePhase.FOLLICULAR, stats.phase)
    }

    @Test
    fun `only positive settings are fallbacks and deleted settings cannot supply defaults`() {
        val days = listOf(day(LocalDate(2026, 1, 1), period = true))
        val invalid = buildForecast(days, settings(0, -2), LocalDate(2026, 1, 2))
        val deleted = buildForecast(days, settings(28).copy(deletedAt = 1L), LocalDate(2026, 1, 2))
        val valid = buildForecast(days, settings(41, 9), LocalDate(2026, 1, 2))

        listOf(invalid, deleted).forEach {
            assertEquals(0, it.averageLength)
            assertEquals(0, it.periodLength)
            assertEquals(CycleEstimateSource.NONE, it.cycleEstimateSource)
            assertNull(it.nextPeriodStart)
        }
        assertEquals(41, valid.averageLength)
        assertEquals(9, valid.periodLength)
        assertEquals(CycleEstimateSource.SETTINGS, valid.cycleEstimateSource)
        assertEquals(LocalDate(2026, 2, 11), valid.nextPeriodStart)
        assertNull(valid.ovulationDate)
    }

    @Test
    fun `open records do not block intervals or fill dates before the next start`() {
        val periods = listOf(
            CyclePeriod("first", pairId, LocalDate(2026, 1, 1)),
            CyclePeriod("second", pairId, LocalDate(2026, 1, 29))
        )
        val stats = buildForecast(emptyList(), null, LocalDate(2026, 2, 1), periods)

        assertEquals(listOf(28), stats.lengths)
        assertEquals(28, stats.averageLength)
        assertEquals(CyclePhase.FOLLICULAR, stats.phase)
        assertEquals(setOf(LocalDate(2026, 1, 1), LocalDate(2026, 1, 29)), actualPeriodDates(emptyList(), periods, LocalDate(2026, 2, 1)))
        assertFalse(isPeriodOngoing(periods.first(), stats.periods, LocalDate(2026, 2, 1)))
        assertTrue(isPeriodOngoing(periods.last(), stats.periods, LocalDate(2026, 2, 1)))
    }

    @Test
    fun `overdue expected date stays in the past without generating new records`() {
        val periods = records(listOf(28, 28, 28), duration = 5)
        val lastStart = periods.last().start
        val onExpected = buildForecast(emptyList(), null, lastStart.plusDays(28), periods)
        val overdue = buildForecast(emptyList(), null, lastStart.plusDays(100), periods)

        assertFalse(onExpected.expectedDatePassed)
        assertEquals(lastStart.plusDays(14), onExpected.ovulationDate)
        assertTrue(overdue.expectedDatePassed)
        assertEquals(lastStart.plusDays(28), overdue.nextPeriodStart)
        assertEquals(-72L, overdue.daysUntilNextPeriod)
        assertEquals(101, overdue.currentDay)
        assertEquals(periods, overdue.periods)
        assertFalse(overdue.isLate)
        assertNull(overdue.ovulationDate)
        assertNull(overdue.fertileStart)
        assertNull(overdue.fertileEnd)
        assertEquals(CyclePhase.FOLLICULAR, overdue.phase)
    }

    @Test
    fun `cycle estimate of fourteen and overlapping duration suppress ovulation`() {
        val short = records(listOf(14, 14, 14), duration = 1)
        val longPeriod = records(listOf(28, 28, 28), duration = 14)
        val shorterPeriod = records(listOf(28, 28, 28), duration = 13)

        assertNull(buildForecast(emptyList(), null, short.last().start.plusDays(1), short).ovulationDate)
        assertNull(buildForecast(emptyList(), null, longPeriod.last().start.plusDays(13), longPeriod).ovulationDate)
        assertEquals(
            shorterPeriod.last().start.plusDays(14),
            buildForecast(emptyList(), null, shorterPeriod.last().start.plusDays(12), shorterPeriod).ovulationDate
        )
    }

    @Test
    fun `future starts and future ends cannot change the estimate`() {
        val today = LocalDate(2026, 1, 10)
        val periods = listOf(
            CyclePeriod("started", pairId, LocalDate(2026, 1, 1), LocalDate(2026, 1, 20)),
            CyclePeriod("future", pairId, LocalDate(2026, 1, 29), LocalDate(2026, 2, 2))
        )
        val stats = buildForecast(emptyList(), null, today, periods)

        assertEquals(0, stats.averageLength)
        assertEquals(0, stats.periodLength)
        assertEquals(emptyList(), stats.lengths)
        assertNull(stats.nextPeriodStart)
        assertEquals(listOf(periods.first()), stats.periods)
        assertEquals(setOf(LocalDate(2026, 1, 1)), actualPeriodDates(emptyList(), periods, today))
        assertEquals(LocalDate(2026, 2, 2), periods.last().endInclusive)
    }

    @Test
    fun `year boundary and leap day use calendar distances`() {
        val periods = listOf(
            CyclePeriod("december", pairId, LocalDate(2023, 12, 31)),
            CyclePeriod("january", pairId, LocalDate(2024, 1, 28)),
            CyclePeriod("february", pairId, LocalDate(2024, 2, 25), LocalDate(2024, 3, 1)),
            CyclePeriod("march", pairId, LocalDate(2024, 3, 24))
        )
        val stats = buildForecast(emptyList(), null, LocalDate(2024, 3, 25), periods)

        assertEquals(listOf(28, 28, 28), stats.lengths)
        assertEquals(6, stats.periodLength)
        assertEquals(LocalDate(2024, 4, 21), stats.nextPeriodStart)
        assertEquals(LocalDate(2024, 4, 7), stats.ovulationDate)
        assertTrue(LocalDate(2024, 2, 29) in actualPeriodDates(emptyList(), periods, LocalDate(2024, 3, 25)))
    }
}
