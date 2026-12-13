@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem

import androidx.compose.ui.window.ComposeUIViewController
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.platformContext
import app.vdvoem.core.domain.model.Poke
import app.vdvoem.core.sync.IncomingPokeHandler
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
        VdvoemApp()
    }
}
