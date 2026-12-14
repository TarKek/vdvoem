@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.feature.calendar

import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.time.*
import app.vdvoem.feature.calendar.resources.*
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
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
        val pending = pendingIds()
        val calendar = pending.filter { it.startsWith("event_") }
        val available = (64 - (pending.size - calendar.size)).coerceAtLeast(0)
        // iOS не вызывает Worker после доставки. Заранее ставим и следующие годовщины.
        val schedule = calendarReminderSchedule(
            events = events,
            settings = settings,
            timeZone = TimeZone.currentSystemDefault(),
            annualOccurrences = 4
        ).take(available)
        val obsolete = calendar - schedule.map { it.identifier }.toSet()
        if (obsolete.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(obsolete)
        enqueue(schedule, settings)
    }

    private suspend fun pendingIds(): List<String> = suspendCoroutine { continuation ->
        center.getPendingNotificationRequestsWithCompletionHandler { requests ->
            continuation.resume(requests.orEmpty().filterIsInstance<UNNotificationRequest>().map { it.identifier })
        }
    }

    private suspend fun enqueue(schedule: List<ScheduledCalendarReminder>, settings: ReminderSettings) {
        schedule.forEach { reminder ->
            val date = reminder.occurrence.minusDays(reminder.offsetDays.toLong())
            val components = NSDateComponents().apply {
                year = date.year.toLong()
                month = date.monthNumber.toLong()
                day = date.dayOfMonth.toLong()
                hour = settings.hour.toLong()
                minute = 0
            }
            val days = reminder.offsetDays
            val body = if (days == 0) getString(Res.string.calendar_reminder_today) else getString(
                Res.string.calendar_reminder_in_days, getPluralString(Res.plurals.calendar_days_left, days, days)
            )
            val content = UNMutableNotificationContent().apply {
                setTitle(reminder.title)
                setBody(body)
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
            suspendCoroutine<Unit> { continuation ->
                center.addNotificationRequest(request, withCompletionHandler = { continuation.resume(Unit) })
            }
        }
    }

    override suspend fun scheduleNextAnnual(
        event: CalendarEvent,
        previousOccurrence: LocalDate,
        settings: ReminderSettings
    ) {
        enqueue(nextAnnualReminders(event, previousOccurrence, settings), settings)
    }
}
