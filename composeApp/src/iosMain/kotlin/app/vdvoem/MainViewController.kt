@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem

import androidx.compose.ui.window.ComposeUIViewController
import androidx.compose.runtime.LaunchedEffect
import app.vdvoem.core.ui.platform.rememberPlatformActions
import app.vdvoem.core.sync.SyncController
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.platformContext
import app.vdvoem.core.domain.model.Poke
import app.vdvoem.core.sync.IncomingPokeHandler
import app.vdvoem.core.sync.IncomingQuizHandler
import app.vdvoem.feature.quizzes.quizStartNotification
import app.vdvoem.di.appKoinModule
import app.vdvoem.feature.calendar.CalendarReminderObserver
import app.vdvoem.widget.IosWidgetRefresher
import org.koin.core.context.startKoin
import org.koin.dsl.module
import org.koin.mp.KoinPlatformTools
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.UIKit.UIViewController

private var widgetRefresher: IosWidgetRefresher? = null

private fun initializeKoin() {
    val context = KoinPlatformTools.defaultContext()
    if (context.getOrNull() == null) {
        val iosPlatformModule = module {
            single<PlatformContext> { platformContext() }
            single<IncomingPokeHandler> { IosIncomingPokeHandler() }
            single<IncomingQuizHandler> {
                IncomingQuizHandler { start ->
                    val text = quizStartNotification(start.payload) ?: return@IncomingQuizHandler
                    val content = UNMutableNotificationContent().apply {
                        setTitle(text.title)
                        setBody(text.message)
                        setSound(UNNotificationSound.defaultSound)
                    }
                    val request = UNNotificationRequest.requestWithIdentifier(
                        identifier = "quiz_${start.id}", content = content, trigger = null
                    )
                    UNUserNotificationCenter.currentNotificationCenter()
                        .addNotificationRequest(request, withCompletionHandler = null)
                }
            }
        }
        startKoin {
            modules(iosPlatformModule, appKoinModule)
        }
    }

    val koin = context.get()
    koin.get<CalendarReminderObserver>().start()
    if (widgetRefresher == null) {
        widgetRefresher = IosWidgetRefresher.fromKoin().also { it.start() }
    }
}

/** Called by the UIKit host during process teardown. */
fun stopIosWidgetRefresher() {
    widgetRefresher?.stop()
    widgetRefresher = null
}

/** Delivers synced pokes as iOS local notifications; no APNs registration is involved. */
private class IosIncomingPokeHandler : IncomingPokeHandler {
    override suspend fun onIncoming(pokes: List<Poke>) {
        val latest = pokes.maxByOrNull { it.createdAt } ?: return
        if (latest.text.isBlank()) return

        val content = UNMutableNotificationContent().apply {
            setTitle("Вдвоём")
            setBody(latest.text)
            setSound(UNNotificationSound.defaultSound)
        }
        val request = UNNotificationRequest.requestWithIdentifier(
            identifier = "poke_${latest.id}",
            content = content,
            trigger = null
        )
        UNUserNotificationCenter.currentNotificationCenter()
            .addNotificationRequest(request, withCompletionHandler = null)
    }
}

fun MainViewController(): UIViewController {
    initializeKoin()
    return ComposeUIViewController {
        val actions = rememberPlatformActions()
        val sync = koinInject<SyncController>()
        LaunchedEffect(sync) {
            sync.settings.first { it.isConfigured && it.enabled }
            actions.requestNotificationPermission()
        }
        VdvoemApp()
    }
}
