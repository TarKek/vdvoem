package app.vdvoem.feature.calendar

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.datetime.LocalDate
import app.vdvoem.core.domain.time.withYear

class ReminderDeliveryTest {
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
