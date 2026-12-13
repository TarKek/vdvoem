package app.vdvoem.core.domain.cycle

import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.plusDays
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Регрессии прежнего прогноза; проверяются через существующий публичный API. */
class CycleForecastRegressionTest {
    private fun periodDay(date: String) = CycleDay(
        id = date,
        pairId = "pair",
        dateMillis = Dates.startOfDay(LocalDate.parse(date)),
        period = true,
        updatedAt = 0L
    )

    @Test
    fun `January first and twenty ninth already give a twenty eight day estimate`() {
        val stats = buildForecast(
            listOf(periodDay("2026-01-01"), periodDay("2026-01-29")),
            CycleSettings("pair", "pair", cycleLength = 35, updatedAt = 0L),
            LocalDate(2026, 2, 1)
        )

        assertEquals(listOf(28), stats.lengths)
        assertEquals(28, stats.averageLength)
        assertEquals(LocalDate(2026, 2, 26), stats.nextPeriodStart)
    }

    @Test
    fun `one start without settings cannot invent the next start or duration`() {
        val stats = buildForecast(listOf(periodDay("2026-01-01")), null, LocalDate(2026, 1, 2))

        assertEquals(0, stats.averageLength)
        assertEquals(0, stats.periodLength)
        assertNull(stats.nextPeriodStart)
        assertNull(stats.ovulationDate)
    }

    @Test
    fun `future facts cannot create a historical interval or a prediction`() {
        val stats = buildForecast(
            listOf(periodDay("2026-01-01"), periodDay("2026-01-29")),
            null,
            LocalDate(2026, 1, 10)
        )

        assertEquals(emptyList(), stats.lengths)
        assertEquals(0, stats.averageLength)
        assertNull(stats.nextPeriodStart)
    }

    @Test
    fun `missing a new record never declares a medical delay`() {
        val stats = buildForecast(
            listOf(periodDay("2026-01-01"), periodDay("2026-01-29")),
            null,
            LocalDate(2026, 4, 1)
        )

        assertFalse(stats.isLate)
    }

    @Test
    fun `an extreme positive setting preserves the estimate without overflowing a calendar date`() {
        val stats = buildForecast(
            listOf(periodDay("2026-01-01")),
            CycleSettings("pair", "pair", cycleLength = Int.MAX_VALUE, updatedAt = 0L),
            LocalDate(2026, 1, 2)
        )

        assertEquals(Int.MAX_VALUE, stats.averageLength)
        assertEquals(CycleEstimateSource.SETTINGS, stats.cycleEstimateSource)
        assertEquals(LocalDate(2026, 1, 1).plusDays(Int.MAX_VALUE), stats.nextPeriodStart)
        assertEquals(Int.MAX_VALUE.toLong() - 1, stats.daysUntilNextPeriod)
        assertNull(stats.ovulationDate)
        assertFalse(stats.expectedDatePassed)
    }
}
