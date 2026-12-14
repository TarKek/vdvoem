package app.vdvoem.feature.calendar

import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.model.CalendarEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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
                if (settings.enabled) events to settings else emptyList<CalendarEvent>() to ReminderSettings()
            }.distinctUntilChanged().collect { (events, settings) ->
                scheduler.sync(events, settings)
            }
        }
    }
}
