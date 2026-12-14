package app.vdvoem.feature.calendar

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.datetime.LocalDate
import app.vdvoem.core.domain.time.withYear
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.model.CalendarEvent
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class ReminderDeliveryTest {
    @Test
    fun `late work skips today but keeps the next leap anniversary`() {
        val event = CalendarEvent("e", "p", "Дата", Dates.startOfDay(LocalDate(2024, 2, 29)), annual = true)
        val settings = ReminderSettings(enabled = true)
        assertFalse(shouldDeliverReminder(-1, 0))
        assertFalse(shouldDeliverReminder(0, 7))
        assertTrue(shouldDeliverReminder(0, 0))
        assertTrue(shouldDeliverReminder(5, 7))
        val next = nextAnnualReminders(event, LocalDate(2025, 2, 28), settings,
            Dates.startOfDay(LocalDate(2027, 3, 1)), TimeZone.UTC)
        assertEquals(listOf(7, 0), next.map { it.offsetDays })
        assertTrue(next.all { it.occurrence == LocalDate(2028, 2, 29) })
    }

    @Test
    fun `multi year schedule starts at first actual occurrence with distinct identifiers`() {
        val start = LocalDate(2032, 2, 29)
        val event = CalendarEvent("e", "p", "Дата", Dates.startOfDay(start), annual = true)
        val schedule = calendarReminderSchedule(listOf(event), ReminderSettings(enabled = true),
            Dates.startOfDay(LocalDate(2026, 1, 1)), TimeZone.UTC, annualOccurrences = 2)
        assertEquals(listOf(start, LocalDate(2033, 2, 28)), schedule.map { it.occurrence }.distinct())
        assertEquals(4, schedule.map { it.identifier }.distinct().size)
    }

    @Test
    fun `early annual reminder preserves pending day of event reminder`() = runTest {
        val occurrence = LocalDate(2026, 12, 20)
        // REPLACE использует те же имена для обоих лет: раннее завершение не должно их менять.
        val pending = mutableMapOf("event_anniversary_0" to occurrence)

        rescheduleAnnualAfterDelivery(offsetDays = 7) {
            pending["event_anniversary_7"] = occurrence.withYear(occurrence.year + 1)
            pending["event_anniversary_0"] = occurrence.withYear(occurrence.year + 1)
        }

        assertEquals(mapOf("event_anniversary_0" to occurrence), pending)
    }

    @Test
    fun `day of event reminder allows scheduling both offsets for the next year`() = runTest {
        val occurrence = LocalDate(2026, 12, 20)
        val pending = mutableMapOf<String, LocalDate>()

        rescheduleAnnualAfterDelivery(offsetDays = 0) {
            pending["event_anniversary_7"] = occurrence.withYear(occurrence.year + 1)
            pending["event_anniversary_0"] = occurrence.withYear(occurrence.year + 1)
        }

        assertEquals(
            mapOf(
                "event_anniversary_7" to LocalDate(2027, 12, 20),
                "event_anniversary_0" to LocalDate(2027, 12, 20)
            ),
            pending
        )
    }

    @Test
    fun `other nonzero reminder offsets never advance the annual occurrence`() = runTest {
        var advances = 0

        listOf(1, 3, 14, -1).forEach { offset ->
            rescheduleAnnualAfterDelivery(offset) { advances++ }
        }

        assertEquals(0, advances)
    }
}
