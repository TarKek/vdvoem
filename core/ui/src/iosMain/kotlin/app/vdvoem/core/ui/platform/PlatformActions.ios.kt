@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.core.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFAudio.AVAudioSession
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT
import platform.Foundation.writeToFile
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIPasteboard
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.popoverPresentationController
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume

actual val supportsDynamicColor: Boolean = false

actual val platformName: String = "iOS"

@Composable
actual fun rememberPlatformActions(): PlatformActions = remember { IosPlatformActions() }

@OptIn(ExperimentalComposeUiApi::class)
@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}

private class IosPlatformActions : PlatformActions {
    override fun openUrl(url: String) {
        val nsUrl = NSURL(string = url) ?: return
        UIApplication.sharedApplication.openURL(
            nsUrl,
            options = emptyMap<Any?, Any?>(),
            completionHandler = null
        )
    }

    override fun shareText(text: String) {
        presentShare(listOf(text))
    }

    override fun copyText(text: String) {
        UIPasteboard.generalPasteboard.string = text
    }

    override suspend fun requestMicrophonePermission(): Boolean =
        suspendCancellableCoroutine { continuation ->
            AVAudioSession.sharedInstance().requestRecordPermission { granted ->
                if (continuation.isActive) continuation.resume(granted)
            }
        }

    override suspend fun requestNotificationPermission(): Boolean =
        suspendCancellableCoroutine { continuation ->
            val options = UNAuthorizationOptionAlert or
                UNAuthorizationOptionBadge or
                UNAuthorizationOptionSound
            UNUserNotificationCenter.currentNotificationCenter()
                .requestAuthorizationWithOptions(options) { granted, _ ->
                    if (continuation.isActive) continuation.resume(granted)
                }
        }

    override fun exportCalendarEvent(title: String, dateMillis: Long, annual: Boolean) {
        val start = icsDate(dateMillis)
        val end = icsDate(dateMillis + DAY_MILLIS)
        val recurrence = if (annual) "\nRRULE:FREQ=YEARLY" else ""
        val payload = buildString {
            appendLine("BEGIN:VCALENDAR")
            appendLine("VERSION:2.0")
            appendLine("PRODID:-//Vdvoem//Calendar Export//EN")
            appendLine("BEGIN:VEVENT")
            appendLine("UID:${NSUUID().UUIDString}@vdvoem")
            appendLine("DTSTAMP:${icsDateTime((NSDate().timeIntervalSince1970 * 1_000).toLong())}")
            appendLine("DTSTART;VALUE=DATE:$start")
            appendLine("DTEND;VALUE=DATE:$end")
            appendLine("SUMMARY:${escapeIcs(title)}")
            append(recurrence)
            appendLine()
            appendLine("END:VEVENT")
            appendLine("END:VCALENDAR")
        }
        val path = NSTemporaryDirectory() + "vdvoem-${NSUUID().UUIDString}.ics"
        val written = (payload as NSString).writeToFile(
            path,
            atomically = true,
            encoding = NSUTF8StringEncoding,
            error = null
        )
        if (written) {
            presentShare(listOf(NSURL.fileURLWithPath(path)))
        }
    }

    private fun icsDate(dateMillis: Long): String {
        val formatter = NSDateFormatter()
        formatter.dateFormat = "yyyyMMdd"
        formatter.timeZone = platform.Foundation.NSTimeZone.timeZoneForSecondsFromGMT(0)
        return formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(dateMillis / 1_000.0))
    }

    private fun icsDateTime(dateMillis: Long): String {
        val formatter = NSDateFormatter()
        formatter.dateFormat = "yyyyMMdd'T'HHmmss'Z'"
        formatter.timeZone = platform.Foundation.NSTimeZone.timeZoneForSecondsFromGMT(0)
        return formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(dateMillis / 1_000.0))
    }

    private fun escapeIcs(value: String): String = value
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\r", "")
        .replace("\n", "\\n")

    private fun presentShare(items: List<Any>) {
        val controller = topViewController() ?: return
        val activity = UIActivityViewController(
            activityItems = items,
            applicationActivities = null
        )
        activity.popoverPresentationController?.sourceView = controller.view
        controller.presentViewController(activity, animated = true, completion = null)
    }
}

private const val DAY_MILLIS = 86_400_000L

private fun topViewController(): UIViewController? {
    val application = UIApplication.sharedApplication
    val windows = application.windows.filterIsInstance<UIWindow>()
    val window = windows.firstOrNull { it.isKeyWindow() }
        ?: windows.firstOrNull()
        ?: return null
    var current = window.rootViewController ?: return null
    while (current.presentedViewController != null) {
        current = current.presentedViewController ?: break
    }
    return current
}
