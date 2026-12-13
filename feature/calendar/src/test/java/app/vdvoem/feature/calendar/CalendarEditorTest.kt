package app.vdvoem.feature.calendar

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.datetime.LocalDate

class CalendarEditorTest {
    @Test
    fun `restored edit waits for loading and resumes with the original save identity`() {
        assertEquals(
            CalendarEditor.Loading,
            calendarEditor(open = true, editingId = "anniversary", state = CalendarUiState())
        )

        val event = EventUi(
            id = "anniversary",
            pairId = "pair-id",
            title = "Годовщина",
            date = LocalDate(2026, 12, 20),
            dateMillis = 1L,
            annual = true,
            daysLeft = 13
        )
        assertEquals(
            CalendarEditor.Ready(editingId = "anniversary", event = event),
            calendarEditor(
                open = true,
                editingId = "anniversary",
                state = CalendarUiState(events = listOf(event), loading = false)
            )
        )
    }

    @Test
    fun `loaded missing event cannot become a new event`() {
        assertEquals(
            CalendarEditor.Missing,
            calendarEditor(
                open = true,
                editingId = "deleted-event",
                state = CalendarUiState(loading = false)
            )
        )
    }

    @Test
    fun `new event remains distinct from a restored edit while loading`() {
        assertEquals(
            CalendarEditor.Ready(editingId = null, event = null),
            calendarEditor(open = true, editingId = null, state = CalendarUiState())
        )
    }

    @Test
    fun `closed editor ignores a stale editing id`() {
        assertEquals(
            CalendarEditor.Closed,
            calendarEditor(open = false, editingId = "anniversary", state = CalendarUiState())
        )
    }
}
