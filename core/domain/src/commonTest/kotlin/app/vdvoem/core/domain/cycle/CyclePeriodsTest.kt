package app.vdvoem.core.domain.cycle

import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CyclePeriod
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.minusDays
import app.vdvoem.core.domain.time.plusDays
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CyclePeriodsTest {
    private val start = LocalDate(2026, 1, 1)
    private val today = LocalDate(2026, 3, 1)

    private fun day(date: LocalDate, id: String = "day-$date", updatedAt: Long = 1L) = CycleDay(
        id = id,
        pairId = "pair",
        dateMillis = Dates.startOfDay(date),
        period = true,
        updatedAt = updatedAt
    )

    private fun legacyRun(from: LocalDate = start, length: Int = 5): List<CycleDay> =
        (0 until length).map { day(from.plusDays(it)) }

    private fun explicit(
        id: String = "explicit",
        from: LocalDate = start,
        endInclusive: LocalDate? = null,
        updatedAt: Long = 10L,
        deletedAt: Long? = null
    ) = CyclePeriod(id, "pair", from, endInclusive, updatedAt, deletedAt)

    @Test
    fun `legacy contiguous days preserve the first UUID and all known facts but no end`() {
        val days = legacyRun()
        val records = periodRecords(days.reversed(), today = today)
        val record = records.single()

        assertEquals(days.first().id, record.id)
        assertEquals("pair", record.pairId)
        assertEquals(start, record.start)
        assertNull(record.endInclusive)
        assertEquals(1L, record.updatedAt)
        assertEquals(days.map { Dates.toLocalDate(it.dateMillis) }.toSet(), actualPeriodDates(days, today = today))
        assertEquals(5, days.size)
    }

    @Test
    fun `gaps split legacy runs while known adjacent days stay a single run`() {
        val days = legacyRun(length = 2) + legacyRun(start.plusDays(3), 2)

        assertEquals(listOf(start, start.plusDays(3)), periodRecords(days, today = today).map { it.start })
        assertEquals(2, periodRecords(days, today = today).size)
        assertEquals(listOf(3), buildForecast(days, null, today).lengths)
    }

    @Test
    fun `editing a legacy UUID replaces its entire run even when dates move`() {
        val days = legacyRun()
        val edited = explicit(days.first().id, start.plusDays(8), start.plusDays(11))

        assertEquals(listOf(edited), periodRecords(days, listOf(edited), today))
        assertEquals(
            setOf(start.plusDays(8), start.plusDays(9), start.plusDays(10), start.plusDays(11)),
            actualPeriodDates(days, listOf(edited), today)
        )
        assertFalse(start in actualPeriodDates(days, listOf(edited), today))
    }

    @Test
    fun `explicit same start replaces legacy even with a different UUID and unknown end`() {
        val days = legacyRun()
        val explicit = explicit()

        assertEquals(listOf(explicit), periodRecords(days, listOf(explicit), today))
        assertEquals(setOf(start), actualPeriodDates(days, listOf(explicit), today))
    }

    @Test
    fun `closed explicit intersection replaces the whole legacy run without making fragments`() {
        val days = legacyRun()
        val explicit = explicit(from = start.plusDays(2), endInclusive = start.plusDays(3))

        assertEquals(listOf(explicit), periodRecords(days, listOf(explicit), today))
        assertEquals(setOf(start.plusDays(2), start.plusDays(3)), actualPeriodDates(days, listOf(explicit), today))
        assertEquals(emptyList(), buildForecast(days, null, today, listOf(explicit)).lengths)
    }

    @Test
    fun `adjacent explicit and legacy ranges remain separate without merging`() {
        val days = legacyRun(length = 3)
        val before = explicit("before", start.minusDays(2), start.minusDays(1))
        val after = explicit("after", start.plusDays(3), start.plusDays(4))
        val records = periodRecords(days, listOf(after, before), today)

        assertEquals(listOf("before", days.first().id, "after"), records.map { it.id })
        assertEquals(listOf(start.minusDays(2), start, start.plusDays(3)), records.map { it.start })
        assertEquals(listOf(2, 3), buildForecast(days, null, today, listOf(after, before)).lengths)
        assertEquals(7, actualPeriodDates(days, listOf(after, before), today).size)
    }

    @Test
    fun `an open explicit record inside a legacy run does not silently absorb it`() {
        val days = legacyRun()
        val explicit = explicit(from = start.plusDays(2))
        val records = periodRecords(days, listOf(explicit), today)

        assertEquals(listOf(start, start.plusDays(2)), records.map { it.start })
        assertEquals(5, actualPeriodDates(days, listOf(explicit), today).size)
        assertEquals(setOf(CyclePeriodValidationError.OVERLAP), validatePeriod(explicit.start, null, days, today = today))
    }

    @Test
    fun `tombstone UUID suppresses a moved legacy run forever without restoring days`() {
        val days = legacyRun()
        val deleted = explicit(days.first().id, start.plusDays(8), deletedAt = 20L)

        assertEquals(emptyList(), periodRecords(days, listOf(deleted), today))
        assertEquals(emptySet(), actualPeriodDates(days, listOf(deleted), today))
        assertNull(buildForecast(days, null, today, listOf(deleted)).lastPeriodStart)
    }

    @Test
    fun `tombstone start suppresses legacy with another UUID`() {
        val days = legacyRun()
        val deleted = explicit(deletedAt = 20L)

        assertEquals(emptyList(), periodRecords(days, listOf(deleted), today))
        assertEquals(emptySet(), actualPeriodDates(days, listOf(deleted), today))
    }

    @Test
    fun `tombstone with only an intersection does not suppress unrelated legacy`() {
        val days = legacyRun()
        val deleted = explicit(from = start.plusDays(1), endInclusive = start.plusDays(2), deletedAt = 20L)

        assertEquals(listOf(days.first().id), periodRecords(days, listOf(deleted), today).map { it.id })
        assertEquals(5, actualPeriodDates(days, listOf(deleted), today).size)
    }

    @Test
    fun `latest explicit update wins and its tombstone does not revive an older version`() {
        val days = legacyRun()
        val original = explicit(days.first().id, endInclusive = start.plusDays(4))
        val shortened = original.copy(endInclusive = start.plusDays(2), updatedAt = 20L)
        val deleted = shortened.copy(updatedAt = 30L, deletedAt = 30L)

        assertEquals(listOf(shortened), periodRecords(days, listOf(shortened, original), today))
        assertEquals(3, actualPeriodDates(days, listOf(shortened, original), today).size)
        assertEquals(emptyList(), periodRecords(days, listOf(deleted, original, shortened), today))
        assertEquals(emptySet(), actualPeriodDates(days, listOf(original, deleted, shortened), today))
    }

    @Test
    fun `deletion wins equal explicit versions regardless of input order`() {
        val original = explicit(endInclusive = start.plusDays(4))
        val tombstone = original.copy(deletedAt = 10L)

        assertEquals(emptyList(), periodRecords(legacyRun(), listOf(original, tombstone), today))
        assertEquals(emptyList(), periodRecords(legacyRun(), listOf(tombstone, original), today))
    }

    @Test
    fun `a newer nonperiod day or deleted day supersedes its older period version`() {
        val original = day(start)
        val unmarked = original.copy(period = false, updatedAt = 2L)
        val deleted = original.copy(updatedAt = 3L, deletedAt = 3L)

        assertEquals(emptyList(), periodRecords(listOf(unmarked, original), today = today))
        assertEquals(emptyList(), periodRecords(listOf(original, deleted), today = today))
        assertEquals(emptySet(), actualPeriodDates(listOf(original, deleted), today = today))
    }

    @Test
    fun `future facts stay in inputs and cannot change present records or durations`() {
        val futureDay = day(today.plusDays(1))
        val futurePeriod = explicit("future", today.plusDays(10), today.plusDays(13))
        val days = listOf(day(start), futureDay)
        val periods = listOf(futurePeriod)

        assertEquals(listOf(start), periodRecords(days, periods, today).map { it.start })
        assertEquals(setOf(start), actualPeriodDates(days, periods, today))
        assertEquals(2, days.size)
        assertEquals(futurePeriod, periods.single())
    }

    @Test
    fun `future known start does not clear ongoing status until that date`() {
        val current = explicit()
        val future = explicit("future", today.plusDays(1))

        assertTrue(isPeriodOngoing(current, listOf(current, future), today))
        assertFalse(isPeriodOngoing(current, listOf(current, future), today.plusDays(1)))
        assertFalse(isPeriodOngoing(future, listOf(current, future), today))
        assertFalse(isPeriodOngoing(current.copy(endInclusive = start), listOf(current), today))
        assertFalse(isPeriodOngoing(current.copy(deletedAt = 20L), listOf(current), today))
    }

    @Test
    fun `leap and year transition legacy dates are adjacent in UTC`() {
        val year = listOf(day(LocalDate(2023, 12, 31)), day(LocalDate(2024, 1, 1)))
        val leap = listOf(day(LocalDate(2024, 2, 28)), day(LocalDate(2024, 2, 29)), day(LocalDate(2024, 3, 1)))

        assertEquals(listOf(LocalDate(2023, 12, 31), LocalDate(2024, 2, 28)), periodRecords(year + leap, today = today).map { it.start })
        assertEquals(5, actualPeriodDates(year + leap, today = today).size)
    }

    @Test
    fun `legacy epoch dates roundtrip UTC midnight including leap day and the epoch`() {
        val cases = listOf(
            LocalDate(1969, 12, 31) to -86_400_000L,
            LocalDate(1970, 1, 1) to 0L,
            LocalDate(2024, 2, 29) to 1_709_164_800_000L,
            LocalDate(2026, 1, 1) to 1_767_225_600_000L
        )

        cases.forEach { (date, millis) ->
            assertEquals(millis, Dates.startOfDay(date))
            assertEquals(date, Dates.toLocalDate(millis))
            assertEquals(millis, Dates.toPickerMillis(millis + 43_200_000L))
            assertEquals(millis, Dates.fromPickerMillis(millis + 43_200_000L))
            assertEquals(date, periodRecords(listOf(day(date).copy(dateMillis = millis)), today = today).single().start)
        }
    }
}
