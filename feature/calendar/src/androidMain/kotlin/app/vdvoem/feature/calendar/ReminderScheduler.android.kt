package app.vdvoem.feature.calendar

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.time.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import java.util.concurrent.TimeUnit

internal actual fun createReminderScheduler(context: PlatformContext): ReminderScheduler =
    AndroidReminderScheduler(context)

/** WorkManager отвечает только за доставку; даты и смещения рассчитаны в commonMain. */
internal class AndroidReminderScheduler(private val context: Context) : ReminderScheduler {
    private val lock = Mutex()
    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    override suspend fun sync(events: List<CalendarEvent>, settings: ReminderSettings) = lock.withLock {
        withContext(Dispatchers.IO) {
            workManager.cancelAllWorkByTag(ReminderScheduler.TAG)
            val now = currentTimeMillis()
            calendarReminderSchedule(events, settings, now).forEach { enqueue(it, now) }
        }
    }

    override fun cancel(eventId: String) {
        workManager.cancelAllWorkByTag(eventTag(eventId))
    }

    override fun cancelAll() {
        workManager.cancelAllWorkByTag(ReminderScheduler.TAG)
    }

    override suspend fun scheduleNextAnnual(
        event: CalendarEvent,
        previousOccurrence: LocalDate,
        settings: ReminderSettings
    ) = lock.withLock {
        if (!event.annual || !settings.enabled) return@withLock
        withContext(Dispatchers.IO) {
            val next = Dates.toLocalDate(event.dateMillis).withYear(previousOccurrence.year + 1)
            val now = currentTimeMillis()
            remindersForOccurrence(event, next, settings, now, TimeZone.currentSystemDefault())
                .forEach { enqueue(it, now) }
        }
    }

    private fun enqueue(reminder: ScheduledCalendarReminder, now: Long) {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(reminder.triggerAtMillis - now, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(
                ReminderWorker.KEY_EVENT_ID to reminder.eventId,
                ReminderWorker.KEY_TITLE to reminder.title,
                ReminderWorker.KEY_DATE_MILLIS to Dates.startOfDay(reminder.occurrence),
                ReminderWorker.KEY_OFFSET_DAYS to reminder.offsetDays
            ))
            .addTag(ReminderScheduler.TAG)
            .addTag(eventTag(reminder.eventId))
            .build()
        workManager.enqueueUniqueWork(
            "event_${reminder.eventId}_${reminder.offsetDays}",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun eventTag(eventId: String): String = "calendar_event_$eventId"
}
