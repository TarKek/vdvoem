package app.vdvoem.ui.dashboard

import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.data.CountdownConfig
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CountdownResolverTest {
    @Test
    fun elapsedTimeStartsAtFirstOccurrence() {
        val start = LocalDate(2028, 12, 20)
        val event = CalendarEvent("event", "pair", "Дата", Dates.startOfDay(start), annual = true)
        val config = CountdownConfig(CountdownConfig.TARGET_EVENT, event.id, CountdownConfig.DIRECTION_SINCE)
        assertNull(resolveCountdown(config, listOf(event), null, LocalDate(2026, 12, 21)))
        assertEquals(0L, resolveCountdown(config, listOf(event), null, start)?.days)
    }
}
