package app.vdvoem

import android.app.Application
import android.app.NotificationManager
import androidx.work.WorkManager
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.domain.repository.CycleRepository
import app.vdvoem.core.sync.IncomingPokeHandler
import app.vdvoem.core.sync.IncomingQuizHandler
import app.vdvoem.notify.QuizNotifier
import app.vdvoem.core.sync.SyncController
import app.vdvoem.core.sync.SyncScheduling
import app.vdvoem.core.sync.SyncSettingsStore
import app.vdvoem.di.appKoinModule
import app.vdvoem.notify.PokeNotifier
import app.vdvoem.push.PushService
import app.vdvoem.widget.WidgetRefresher
import app.vdvoem.feature.calendar.CalendarReminderObserver
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.logger.Level
import org.koin.dsl.module
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

class VdvoemApplication : Application() {

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()

        // Удаляем старые задачи напоминаний до инициализации остальных компонентов приложения.
        runCatching { WorkManager.getInstance(this).cancelAllWorkByTag("diary_reminder") }
        runCatching {
            val notifications = getSystemService(NotificationManager::class.java)
            notifications.activeNotifications
                .filter { it.notification.channelId == "diary_reminders" }
                .forEach { notifications.cancel(it.tag, it.id) }
            notifications.deleteNotificationChannel("diary_reminders")
        }

        // Общие модули получают только платформенный контекст и контракт уведомлений.
        val androidPlatformModule = module {
            single<PlatformContext> { this@VdvoemApplication }
            single<IncomingPokeHandler> { PokeNotifier(context = get()) }
            single<IncomingQuizHandler> { QuizNotifier(context = get()) }
        }
        startKoin {
            androidLogger(if (BuildConfig.DEBUG) Level.ERROR else Level.NONE)
            androidContext(this@VdvoemApplication)
            modules(androidPlatformModule, appKoinModule)
        }

        // Канал сердечек создаём заранее: уведомление может прийти из фонового воркера.
        runCatching { PokeNotifier.ensureChannel(this) }

        val koin = GlobalContext.get()
        koin.get<CalendarReminderObserver>().start()
        applicationScope.launch {
            val cycle = koin.get<CycleRepository>()
            merge(cycle.observeDays(), cycle.observeSettings()).collect {
                WidgetRefresher.requestRefresh(this@VdvoemApplication)
            }
        }

        // Запуск после create/join/enable, остановка после leave/disable — без reopen Activity.
        applicationScope.launch {
            koin.get<SyncSettingsStore>().settings
                .map { it.isConfigured && it.enabled }
                .distinctUntilChanged()
                .collect { active ->
                    // Восстанавливаем и после обновления или прерванного подключения пары.
                    // Уникальная периодическая работа с KEEP сохраняет прежний срок запуска.
                    if (active) runCatching { koin.get<SyncScheduling>().schedulePeriodic() }
                    runCatching { if (active) PushService.start(this@VdvoemApplication) else PushService.stop(this@VdvoemApplication) }
                }
        }

        // Первый синк сразу после старта: local-first, сеть может быть недоступна — WorkManager повторит.
        runCatching {
            GlobalContext.get().get<SyncController>().syncInBackground()
        }
    }
}
