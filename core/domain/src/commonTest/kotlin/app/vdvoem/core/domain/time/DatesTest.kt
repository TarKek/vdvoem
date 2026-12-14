@file:OptIn(kotlin.time.ExperimentalTime::class)

package app.vdvoem.core.domain.time

import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.test.Test
import app.vdvoem.core.domain.time.plusDays
import app.vdvoem.core.domain.time.minusDays
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Чистая логика дат: без Android и JVM API. Date-only значения не зависят от системной зоны.
 */
class DatesTest {
    @Test
    fun annualScheduleStartsOnStoredDate() {
        val start = LocalDate(2032, 2, 29)
        for (today in listOf(LocalDate(2026, 1, 1), LocalDate(2026, 12, 31), start)) {
            assertEquals(start, Dates.nextOccurrence(millis(start), true, today))
        }
    }


    private fun millis(date: LocalDate): Long = Dates.startOfDay(date)

    private fun utcMidnight(date: LocalDate): Long = Dates.startOfDay(date)

    // --- nextOccurrence: годовщина ---

    @Test
    fun `nextOccurrence annual keeps today when anniversary is today`() {
        val anniversary = LocalDate(2020, 5, 20)
        val today = LocalDate(2025, 5, 20)

        val next = Dates.nextOccurrence(millis(anniversary), annual = true, today = today)

        assertEquals(today, next)
        assertEquals(0L, Dates.daysUntil(next, today))
    }

    @Test
    fun `nextOccurrence annual moves to this year when date is ahead`() {
        val anniversary = LocalDate(2020, 12, 31)
        val today = LocalDate(2026, 11, 14)

        val next = Dates.nextOccurrence(millis(anniversary), annual = true, today = today)

        assertEquals(LocalDate(2026, 12, 31), next)
        assertEquals(47L, Dates.daysUntil(next, today))
    }

    @Test
    fun `nextOccurrence annual moves to next year when this year has passed`() {
        val anniversary = LocalDate(2020, 3, 15)
        val today = LocalDate(2026, 11, 14)

        val next = Dates.nextOccurrence(millis(anniversary), annual = true, today = today)

        assertEquals(LocalDate(2027, 3, 15), next)
        assertTrue(next.isAfter(today))
    }

    @Test
    fun `nextOccurrence annual handles anniversary created in a past year`() {
        val anniversary = LocalDate(2019, 11, 14)
        val today = LocalDate(2026, 11, 14)

        val next = Dates.nextOccurrence(millis(anniversary), annual = true, today = today)

        assertEquals(today, next)
    }

    @Test
    fun `nextOccurrence non annual keeps stored date even if it is in the past`() {
        val stored = LocalDate(2026, 1, 10)
        val today = LocalDate(2026, 11, 14)

        val next = Dates.nextOccurrence(millis(stored), annual = false, today = today)

        assertEquals(stored, next)
    }

    @Test
    fun `nextOccurrence leap day anniversary stays in February`() {
        val anniversary = LocalDate(2020, 2, 29)
        val today = LocalDate(2025, 6, 1)

        val next = Dates.nextOccurrence(millis(anniversary), annual = true, today = today)

        assertEquals(2, next.monthNumber)
        assertTrue(!next.isBefore(today))
    }

    @Test
    fun `withYear clamps leap day to February 28`() {
        assertEquals(LocalDate(2025, 2, 28), LocalDate(2020, 2, 29).withYear(2025))
        assertEquals(LocalDate(2028, 2, 29), LocalDate(2020, 2, 29).withYear(2028))
    }

    @Test
    fun `yearMonth preserves month arithmetic and month length`() {
        val month = YearMonth(2024, 2)

        assertEquals(29, month.lengthOfMonth())
        assertEquals(YearMonth(2024, 3), month.plusMonths(1))
        assertEquals(LocalDate(2024, 2, 29), month.atEndOfMonth())
        assertEquals(month, YearMonth.from(month.atDay(14)))
    }

    // --- daysUntil ---

    @Test
    fun `daysUntil is zero for the same day`() {
        val today = LocalDate(2026, 11, 14)

        assertEquals(0L, Dates.daysUntil(today, today))
    }

    @Test
    fun `daysUntil is one for tomorrow`() {
        val today = LocalDate(2026, 11, 14)

        assertEquals(1L, Dates.daysUntil(today.plusDays(1), today))
    }

    @Test
    fun `daysUntil is negative for a past date`() {
        val today = LocalDate(2026, 11, 14)

        assertEquals(-5L, Dates.daysUntil(today.minusDays(5), today))
        assertTrue(Dates.daysUntil(today.minusDays(5), today) < 0)
    }

    // --- startOfDay ---

    @Test
    fun `startOfDay returns UTC midnight of the same date`() {
        val date = LocalDate(2026, 3, 1)

        val start = Dates.startOfDay(date)

        assertEquals(date, Instant.fromEpochMilliseconds(start).toLocalDateTime(TimeZone.UTC).date)
        assertEquals(date, Dates.toLocalDate(start))
    }

    @Test
    fun `startOfDay of consecutive days differs by exactly one calendar day`() {
        val date = LocalDate(2026, 3, 1)

        val first = Dates.toLocalDate(Dates.startOfDay(date))
        val second = Dates.toLocalDate(Dates.startOfDay(date.plusDays(1)))

        assertEquals(1L, Dates.daysUntil(second, first))
        assertTrue(Dates.startOfDay(date.plusDays(1)) > Dates.startOfDay(date))
    }

    // --- DatePicker и хранение используют одну UTC-полночь ---

    @Test
    fun `fromPickerMillis keeps utc midnight`() {
        val date = LocalDate(2026, 7, 4)

        val local = Dates.fromPickerMillis(utcMidnight(date))

        assertEquals(Dates.startOfDay(date), local)
        assertEquals(date, Dates.toLocalDate(local))
        assertEquals(date, Instant.fromEpochMilliseconds(local).toLocalDateTime(TimeZone.UTC).date)
    }

    @Test
    fun `toPickerMillis converts local midnight to utc midnight`() {
        val date = LocalDate(2026, 7, 4)

        val picker = Dates.toPickerMillis(Dates.startOfDay(date))

        assertEquals(utcMidnight(date), picker)
        assertEquals(date, Dates.toLocalDate(picker))
    }

    @Test
    fun `picker millis survive the full round trip`() {
        val date = LocalDate(2026, 12, 31)
        val picker = utcMidnight(date)

        val stored = Dates.fromPickerMillis(picker)

        assertEquals(picker, Dates.toPickerMillis(stored))
        assertEquals(date, Dates.toLocalDate(stored))
    }

    // --- format ---

    @Test
    fun `format prints russian day month and year`() {
        assertEquals("15 марта 2020", Dates.format(LocalDate(2020, 3, 15), language = "ru"))
        assertEquals("1 января 2026", Dates.format(LocalDate(2026, 1, 1), language = "ru"))
    }
}
