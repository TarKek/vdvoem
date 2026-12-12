package app.vdvoem.feature.calendar

import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.domain.model.CalendarEvent
import kotlinx.datetime.LocalDate

/** Общий контракт: расчёты дат общие, доставка принадлежит ОС. */
interface ReminderScheduler {
    suspend fun sync(
        events: List<CalendarEvent>,
        settings: ReminderSettings = ReminderSettings(enabled = true)
    )

    fun cancel(eventId: String)
    fun cancelAll()

    suspend fun scheduleNextAnnual(
        event: CalendarEvent,
        previousOccurrence: LocalDate,
        settings: ReminderSettings
    )

    companion object {
        const val TAG = "calendar_reminder"
        const val OFFSET_DAY = 0
    }
}

internal expect fun createReminderScheduler(context: PlatformContext): ReminderScheduler
