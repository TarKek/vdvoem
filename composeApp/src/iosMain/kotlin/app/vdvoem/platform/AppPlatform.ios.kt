@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.uikit.LocalUIViewController
import app.vdvoem.update.UpdateInfo
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.create
import platform.Foundation.writeToURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerMode
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.coroutines.resume

@Composable
actual fun rememberAppPlatform(): AppPlatform {
    val host = LocalUIViewController.current
    val documents = remember(host) { IosDocuments(host) }
    DisposableEffect(documents) {
        onDispose { documents.dispose() }
    }
    return remember(host, documents) { IosAppPlatform(documents) }
}

private class IosAppPlatform(private val documents: IosDocuments) : AppPlatform {
    override val versionName: String = NSBundleVersion.versionName
    override val supportsApkUpdates: Boolean = false

    override suspend fun checkUpdate(): UpdateInfo? = null
    override suspend fun downloadAndInstall(info: UpdateInfo): Boolean = false
    override suspend fun exportBackup(json: String): Boolean? = documents.export(json)
    override suspend fun importBackup(): String? = documents.import()
    override suspend fun partnerNotificationsAllowed(): Boolean = suspendCancellableCoroutine { continuation ->
        UNUserNotificationCenter.currentNotificationCenter().getNotificationSettingsWithCompletionHandler { settings ->
            val status = settings?.authorizationStatus
            continuation.resume(status != null && status != UNAuthorizationStatusDenied &&
                status != UNAuthorizationStatusNotDetermined)
        }
    }

    override fun openNotificationSettings() {
        val url = NSURL(string = UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any?>(), completionHandler = null)
    }

    override fun backgroundNotificationsSupported(): Boolean = false
    override fun backgroundNotificationsEnabled(): Boolean = false
    override fun requestBackgroundNotifications() = Unit
}

private object NSBundleVersion {
    val versionName: String = platform.Foundation.NSBundle.mainBundle
        .objectForInfoDictionaryKey("CFBundleShortVersionString") as? String
        ?: platform.Foundation.NSBundle.mainBundle
            .objectForInfoDictionaryKey("CFBundleVersion") as? String
        ?: ""
}

private class IosDocuments(private val host: UIViewController) {
    private var delegate: PickerDelegate? = null
    private var pending: CancellableContinuation<NSURL?>? = null
    private var disposed = false

    suspend fun import(): String? {
        val url = pickImport() ?: return null
        return withContext(Dispatchers.Default) {
            val coordinated = runCatching { url.startAccessingSecurityScopedResource() }.getOrDefault(false)
            try {
                val data = NSData.create(contentsOfURL = url)
                    ?: error("Не удалось открыть резервную копию")
                data.toByteArray().decodeToString()
            } finally {
                if (coordinated) url.stopAccessingSecurityScopedResource()
            }
        }
    }

    suspend fun export(json: String): Boolean? {
        val source = withContext(Dispatchers.Default) {
            val path = NSTemporaryDirectory() + "vdvoem-${NSUUID().UUIDString}.json"
            val url = NSURL.fileURLWithPath(path)
            val data = json.encodeToByteArray().toNSData()
            check(data.writeToURL(url, atomically = true)) { "Не удалось создать резервную копию" }
            url
        }
        return try {
            exportPicker(source) ?: return null
            true
        } finally {
            runCatching { NSFileManager.defaultManager.removeItemAtURL(source, error = null) }
        }
    }

    private suspend fun pickImport(): NSURL? = suspendCancellableCoroutine { continuation ->
        begin(continuation)
        val picker = UIDocumentPickerViewController(
            documentTypes = listOf("public.json", "public.data"),
            inMode = UIDocumentPickerMode.UIDocumentPickerModeImport
        )
        present(picker)
    }

    private suspend fun exportPicker(source: NSURL): NSURL? = suspendCancellableCoroutine { continuation ->
        begin(continuation)
        val picker = UIDocumentPickerViewController(
            forExportingURLs = listOf(source),
            asCopy = true
        )
        present(picker)
    }

    private fun begin(continuation: CancellableContinuation<NSURL?>) {
        check(!disposed) { "Экран закрыт" }
        check(pending == null) { "Системный диалог файла уже открыт" }
        pending = continuation
        continuation.invokeOnCancellation {
            pending = null
            delegate = null
        }
    }

    private fun present(picker: UIDocumentPickerViewController) {
        val listener = PickerDelegate { url ->
            val continuation = pending
            pending = null
            delegate = null
            if (continuation?.isActive == true) continuation.resume(url)
        }
        delegate = listener
        picker.delegate = listener
        host.presentViewController(picker, animated = true, completion = null)
    }

    fun dispose() {
        disposed = true
        pending?.cancel()
        pending = null
        delegate = null
    }
}

private class PickerDelegate(
    private val callback: (NSURL?) -> Unit
) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentsAtURLs: List<*>
    ) {
        callback(didPickDocumentsAtURLs.firstOrNull() as? NSURL)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        callback(null)
    }
}

private fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData.create(bytes = null, length = 0uL)
    else usePinned { pinned -> NSData.create(bytes = pinned.addressOf(0), length = size.toULong()) }

private fun NSData.toByteArray(): ByteArray {
    check(length <= Int.MAX_VALUE.toULong()) { "Резервная копия слишком большая" }
    return ByteArray(length.toInt()).also { output ->
        if (output.isNotEmpty()) output.usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    }
}
