package app.vdvoem.feature.calendar

import app.vdvoem.core.domain.repository.CalendarRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Обновляет расписание при изменениях локальной БД, пока процесс приложения работает. */
class CalendarReminderObserver(
    private val repository: CalendarRepository,
    private val preferences: ReminderPreferences,
    private val scheduler: ReminderScheduler
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var observation: Job? = null

    fun start() {
        if (observation?.isActive == true) return
        observation = scope.launch {
            combine(repository.observeEvents(), preferences.settings) { events, settings ->
                events to settings
            }.collect { (events, settings) ->
                if (settings.enabled) scheduler.sync(events, settings) else scheduler.cancelAll()
            }
        }
    }
}
