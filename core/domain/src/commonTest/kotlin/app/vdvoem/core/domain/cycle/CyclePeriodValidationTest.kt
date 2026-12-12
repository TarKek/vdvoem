package app.vdvoem.core.domain.cycle

import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CyclePeriod
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.minusDays
import app.vdvoem.core.domain.time.plusDays
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CyclePeriodValidationTest {
    private val today = LocalDate(2026, 3, 1)
    private val start = LocalDate(2026, 1, 1)

    private fun period(from: LocalDate = start, end: LocalDate? = null) =
        CyclePeriod("period", "pair", from, end, updatedAt = 1L)

    @Test
    fun `start and end must not be future dates`() {
        assertEquals(
            setOf(CyclePeriodValidationError.START_IN_FUTURE),
            validatePeriod(today.plusDays(1), null, today = today)
        )
        assertEquals(
            setOf(CyclePeriodValidationError.END_IN_FUTURE),
            validatePeriod(start, today.plusDays(1), today = today)
        )
        assertEquals(
            setOf(CyclePeriodValidationError.START_IN_FUTURE, CyclePeriodValidationError.END_IN_FUTURE),
            validatePeriod(today.plusDays(1), today.plusDays(3), today = today)
        )
        assertTrue(validatePeriod(today, today, today = today).isEmpty())
    }

    @Test
    fun `end before start is rejected while a one day record and unknown end are valid`() {
        assertEquals(
            setOf(CyclePeriodValidationError.END_BEFORE_START),
            validatePeriod(start, start.minusDays(1), today = today)
        )
        assertTrue(validatePeriod(start, start, today = today).isEmpty())
        assertTrue(validatePeriod(start, null, today = today).isEmpty())
    }

    @Test
    fun `overlap includes either boundary and a range containing another record`() {
        val existing = listOf(period(start.plusDays(2), start.plusDays(5)))
        val overlap = setOf(CyclePeriodValidationError.OVERLAP)

        assertEquals(overlap, validatePeriod(start, start.plusDays(2), periods = existing, today = today))
        assertEquals(overlap, validatePeriod(start.plusDays(5), start.plusDays(6), periods = existing, today = today))
        assertEquals(overlap, validatePeriod(start.plusDays(3), null, periods = existing, today = today))
        assertEquals(overlap, validatePeriod(start, start.plusDays(7), periods = existing, today = today))
        assertTrue(validatePeriod(start, start.plusDays(1), periods = existing, today = today).isEmpty())
        assertTrue(validatePeriod(start.plusDays(6), start.plusDays(7), periods = existing, today = today).isEmpty())
    }

    @Test
    fun `open record occupies its start only and cannot block the next beginning`() {
        val existing = listOf(period())

        assertEquals(
            setOf(CyclePeriodValidationError.OVERLAP),
            validatePeriod(start, null, periods = existing, today = today)
        )
        assertEquals(
            setOf(CyclePeriodValidationError.OVERLAP),
            validatePeriod(start.minusDays(2), start.plusDays(2), periods = existing, today = today)
        )
        assertTrue(validatePeriod(start.plusDays(1), null, periods = existing, today = today).isEmpty())
        assertTrue(validatePeriod(start.plusDays(28), start.plusDays(32), periods = existing, today = today).isEmpty())
    }

    @Test
    fun `validation considers every known legacy day even with unknown duration`() {
        val days = (0 until 5).map {
            CycleDay("legacy-$it", "pair", Dates.startOfDay(start.plusDays(it)), period = true, updatedAt = 1L)
        }
        val overlap = setOf(CyclePeriodValidationError.OVERLAP)

        assertEquals(overlap, validatePeriod(start.plusDays(4), null, days = days, today = today))
        assertEquals(overlap, validatePeriod(start.minusDays(1), start, days = days, today = today))
        assertTrue(validatePeriod(start.plusDays(5), null, days = days, today = today).isEmpty())
        assertTrue(validatePeriod(start.minusDays(2), start.minusDays(1), days = days, today = today).isEmpty())
        assertTrue(validatePeriod(start, start.plusDays(6), days = days, today = today, editingId = days.first().id).isEmpty())
    }

    @Test
    fun `editing excludes its own UUID and still rejects another period`() {
        val original = period(start, start.plusDays(3))
        val other = period(start.plusDays(20), start.plusDays(23)).copy(id = "other")
        val periods = listOf(original, other)

        assertTrue(validatePeriod(start, start.plusDays(4), periods = periods, today = today, editingId = original.id).isEmpty())
        assertEquals(
            setOf(CyclePeriodValidationError.OVERLAP),
            validatePeriod(start, start.plusDays(20), periods = periods, today = today, editingId = original.id)
        )
    }

    @Test
    fun `deleted ranges and the legacy they replaced do not block input`() {
        val legacy = listOf(CycleDay("legacy", "pair", Dates.startOfDay(start), period = true, updatedAt = 1L))
        val deleted = period(start, start.plusDays(3)).copy(id = "legacy", deletedAt = 2L)

        assertTrue(validatePeriod(start, start.plusDays(3), days = legacy, periods = listOf(deleted), today = today).isEmpty())
    }
}
