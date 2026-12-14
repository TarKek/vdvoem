@file:OptIn(kotlin.time.ExperimentalTime::class)

package app.vdvoem.feature.calendar

import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.time.*
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** Снимок одной доставки. Идентичный расчёт используют WorkManager и UserNotifications. */
internal data class ScheduledCalendarReminder(
    val eventId: String,
    val title: String,
    val occurrence: LocalDate,
    val offsetDays: Int,
    val triggerAtMillis: Long
) {
    val identifier: String
        get() = "event_${eventId}_${offsetDays}_${occurrence.toEpochDays()}"
}

internal fun reminderTriggerMillis(
    occurrence: LocalDate,
    offsetDays: Int,
    hour: Int,
    timeZone: TimeZone
): Long = LocalDateTime(
    occurrence.minusDays(offsetDays.coerceAtLeast(0).toLong()),
    LocalTime(hour.coerceIn(0, 23), 0)
).toInstant(timeZone).toEpochMilliseconds()

internal fun remindersForOccurrence(
    event: CalendarEvent,
    occurrence: LocalDate,
    settings: ReminderSettings,
    nowMillis: Long,
    timeZone: TimeZone
): List<ScheduledCalendarReminder> {
    if (!settings.enabled || event.deletedAt != null) return emptyList()
    return listOf(settings.leadDays.coerceAtLeast(0), ReminderScheduler.OFFSET_DAY)
        .distinct()
        .mapNotNull { offset ->
            val trigger = reminderTriggerMillis(occurrence, offset, settings.hour, timeZone)
            if (trigger <= nowMillis) null else ScheduledCalendarReminder(
                eventId = event.id,
                title = event.title,
                occurrence = occurrence,
                offsetDays = offset,
                triggerAtMillis = trigger
            )
        }
}

/**
 * Прошедшие разовые события не переносятся. Годовщины считаются из исходной даты,
 * поэтому 29 февраля снова становится 29 февраля в високосный год.
 */
internal fun calendarReminderSchedule(
    events: List<CalendarEvent>,
    settings: ReminderSettings,
    nowMillis: Long = currentTimeMillis(),
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    annualOccurrences: Int = 1,
    earliestDate: LocalDate? = null
): List<ScheduledCalendarReminder> {
    if (!settings.enabled) return emptyList()
    val today = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).date
    return events.filter { it.deletedAt == null }.flatMap { event ->
        var occurrence = Dates.nextOccurrence(event.dateMillis, event.annual, maxOf(today, earliestDate ?: today))
        if (event.annual && reminderTriggerMillis(occurrence, 0, settings.hour, timeZone) <= nowMillis) {
            occurrence = Dates.toLocalDate(event.dateMillis).withYear(occurrence.year + 1)
        }
        val count = if (event.annual) annualOccurrences.coerceAtLeast(1) else 1
        List(count) { index ->
            val date = if (index == 0) occurrence else
                Dates.toLocalDate(event.dateMillis).withYear(occurrence.year + index)
            remindersForOccurrence(event, date, settings, nowMillis, timeZone)
        }.flatten()
    }.sortedBy { it.triggerAtMillis }
}

internal fun nextAnnualReminders(
    event: CalendarEvent,
    previous: LocalDate,
    settings: ReminderSettings,
    now: Long = currentTimeMillis(),
    zone: TimeZone = TimeZone.currentSystemDefault()
): List<ScheduledCalendarReminder> = if (!event.annual) emptyList() else calendarReminderSchedule(
    listOf(event), settings, now, zone, earliestDate = previous.plusDays(1)
)
