package app.vdvoem.core.ui.platform

import android.Manifest
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

actual val supportsDynamicColor: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

actual val platformName: String = "Android"

@Composable
actual fun rememberPlatformActions(): PlatformActions {
    val context = LocalContext.current
    val microphone = remember(context) { AndroidPermissionRequest(context) }
    val notifications = remember(context) { AndroidPermissionRequest(context) }
    val microphoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
        microphone::complete
    )
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
        notifications::complete
    )
    DisposableEffect(microphone, notifications) {
        onDispose {
            microphone.cancel()
            notifications.cancel()
        }
    }
    return remember(context, microphoneLauncher, notificationLauncher) {
        object : PlatformActions {
            override fun openUrl(url: String) {
                context.startUiActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }

            override fun shareText(text: String) {
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, text)
                context.startUiActivity(Intent.createChooser(send, null))
            }

            override fun copyText(text: String) {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Вдвоём", text))
            }

            override suspend fun requestMicrophonePermission(): Boolean =
                microphone.request(Manifest.permission.RECORD_AUDIO) { microphoneLauncher.launch(it) }

            override suspend fun requestNotificationPermission(): Boolean =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifications.request(Manifest.permission.POST_NOTIFICATIONS) {
                        notificationLauncher.launch(it)
                    }
                } else {
                    androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
                }

            override fun exportCalendarEvent(title: String, dateMillis: Long, annual: Boolean) {
                val date = Instant.ofEpochMilli(dateMillis).atOffset(ZoneOffset.UTC).toLocalDate()
                val begin = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
                val end = date.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
                val insert = Intent(Intent.ACTION_INSERT)
                    .setData(CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE, title)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
                    .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                    .putExtra(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
                if (annual) insert.putExtra(CalendarContract.Events.RRULE, "FREQ=YEARLY")
                context.startUiActivity(insert)
            }
        }
    }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}

private fun Context.startUiActivity(intent: Intent) {
    // Работает и с обёрнутым Compose-контекстом, и с контекстом приложения.
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Последовательные запросы не теряют continuation при повторном нажатии кнопки. */
private class AndroidPermissionRequest(private val context: Context) {
    private val mutex = Mutex()
    private var continuation: CancellableContinuation<Boolean>? = null
    private var active = true

    suspend fun request(permission: String, launch: (String) -> Unit): Boolean =
        withContext(Dispatchers.Main.immediate) {
            mutex.withLock {
                check(active) { "PlatformActions is no longer attached to the UI" }
                if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
                    return@withLock true
                }
                // Отменённый caller мог оставить открытым системное окно. Не связываем
                // новый continuation с результатом предыдущего запроса.
                check(continuation == null) { "A permission request is still awaiting a system result" }
                suspendCancellableCoroutine { pending ->
                    continuation = pending
                    pending.invokeOnCancellation {
                        if (continuation === pending) continuation = null
                    }
                    try {
                        launch(permission)
                    } catch (error: Exception) {
                        continuation = null
                        pending.cancel(error)
                    }
                }
            }
        }

    fun complete(granted: Boolean) {
        val pending = continuation
        continuation = null
        if (pending?.isActive == true) pending.resume(granted)
    }

    fun cancel() {
        active = false
        continuation?.cancel()
        continuation = null
    }
}
