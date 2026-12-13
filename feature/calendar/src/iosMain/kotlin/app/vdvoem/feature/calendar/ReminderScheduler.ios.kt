@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.feature.calendar

import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.time.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import platform.Foundation.NSDateComponents
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNNotificationSound

internal actual fun createReminderScheduler(context: PlatformContext): ReminderScheduler =
    IosReminderScheduler()

/** Планирует локальные уведомления iOS; фоновые вычисления и push этим классом не обещаются. */
private class IosReminderScheduler : ReminderScheduler {
    private val center: UNUserNotificationCenter
        get() = UNUserNotificationCenter.currentNotificationCenter()

    override suspend fun sync(events: List<CalendarEvent>, settings: ReminderSettings) {
        center.removeAllPendingNotificationRequests()
        if (!settings.enabled) return
        calendarReminderSchedule(
            events = events,
            settings = settings,
            timeZone = TimeZone.currentSystemDefault()
        ).forEach { reminder ->
            val date = reminder.occurrence.minusDays(reminder.offsetDays.toLong())
            val components = NSDateComponents().apply {
                year = date.year.toLong()
                month = date.monthNumber.toLong()
                day = date.dayOfMonth.toLong()
                hour = settings.hour.toLong()
                minute = 0
            }
            val content = UNMutableNotificationContent().apply {
                setTitle(reminder.title)
                setBody(if (reminder.offsetDays == 0) "Сегодня" else "Через ${reminder.offsetDays} дн.")
                setSound(UNNotificationSound.defaultSound)
            }
            val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(
                dateComponents = components,
                repeats = false
            )
            val request = UNNotificationRequest.requestWithIdentifier(
                identifier = reminder.identifier,
                content = content,
                trigger = trigger
            )
            center.addNotificationRequest(request, withCompletionHandler = null)
        }
    }

    override fun cancel(eventId: String) {
        // Identifier contains the event id, so remove only this event's requests.
        center.getPendingNotificationRequestsWithCompletionHandler { requests ->
            val ids = requests.orEmpty().filterIsInstance<UNNotificationRequest>().mapNotNull { request ->
                request.identifier.takeIf { id -> id.startsWith("event_${eventId}_") }
            }
            if (ids.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(ids)
        }
    }

    override fun cancelAll() {
        center.removeAllPendingNotificationRequests()
    }

    override suspend fun scheduleNextAnnual(
        event: CalendarEvent,
        previousOccurrence: LocalDate,
        settings: ReminderSettings
    ) {
        sync(listOf(event), settings)
    }
}
