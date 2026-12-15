package app.vdvoem.platform

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.vdvoem.update.ApkInstaller
import app.vdvoem.update.UpdateChecker
import app.vdvoem.update.UpdateInfo
import java.io.IOException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Composable
actual fun rememberAppPlatform(): AppPlatform {
    val context = LocalContext.current.applicationContext
    val documents = remember { AndroidDocuments() }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
        documents::onExportResult
    )
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
        documents::onImportResult
    )
    DisposableEffect(documents) {
        onDispose { documents.dispose() }
    }
    return remember(context, documents, exportLauncher, importLauncher) {
        AndroidAppPlatform(
            context = context,
            documents = documents,
            createDocument = { exportLauncher.launch("vdvoem-backup.json") },
            openDocument = { importLauncher.launch(arrayOf("*/*")) }
        )
    }
}

private class AndroidAppPlatform(
    private val context: Context,
    private val documents: AndroidDocuments,
    private val createDocument: () -> Unit,
    private val openDocument: () -> Unit
) : AppPlatform {
    @Suppress("DEPRECATION")
    override val versionName: String = context.packageManager
        .getPackageInfo(context.packageName, 0).versionName.orEmpty()

    override val supportsApkUpdates: Boolean = true

    override suspend fun checkUpdate(): UpdateInfo? = UpdateChecker.check(versionName)

    override suspend fun downloadAndInstall(info: UpdateInfo): Boolean {
        val apk = UpdateChecker.download(context, info.apkUrl)
        val permitted = withContext(Dispatchers.Main.immediate) {
            if (UpdateChecker.canInstall(context)) {
                true
            } else {
                UpdateChecker.requestInstallPermission(context)
                false
            }
        }
        return permitted && withContext(Dispatchers.IO) { ApkInstaller.install(context, apk) }
    }

    override suspend fun exportBackup(json: String): Boolean? {
        val uri = withContext(Dispatchers.Main.immediate) {
            documents.create(createDocument)
        } ?: return null
        return withContext(Dispatchers.IO) {
            val output = context.contentResolver.openOutputStream(uri, "wt")
                ?: throw IOException("Не удалось открыть файл резервной копии для записи")
            output.bufferedWriter(Charsets.UTF_8).use { it.write(json) }
            true
        }
    }

    override suspend fun importBackup(): String? {
        val uri = withContext(Dispatchers.Main.immediate) {
            documents.open(openDocument)
        } ?: return null
        return withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Не удалось открыть файл резервной копии")
            input.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    }

    override suspend fun partnerNotificationsAllowed(): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() && listOf("pokes", "quizzes").none {
            manager.getNotificationChannel(it)?.importance == NotificationManager.IMPORTANCE_NONE
        }
    }

    override fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(intent) }.isFailure) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    override fun backgroundNotificationsSupported(): Boolean = true

    override fun backgroundNotificationsEnabled(): Boolean =
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true

    override fun requestBackgroundNotifications() {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(direct) }.isFailure) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }
}

/** Ожидания живут рядом с launcher: отменённый запрос занимает слот до системного callback. */
private class AndroidDocuments {
    private var export: CancellableContinuation<Uri?>? = null
    private var import: CancellableContinuation<Uri?>? = null
    private var disposed = false

    suspend fun create(launch: () -> Unit): Uri? = suspendCancellableCoroutine { continuation ->
        check(!disposed) { "Экран закрыт" }
        check(export == null && import == null) { "Системный диалог файла уже открыт" }
        export = continuation
        try {
            launch()
        } catch (error: Exception) {
            export = null
            continuation.resumeWithException(error)
        }
    }

    suspend fun open(launch: () -> Unit): Uri? = suspendCancellableCoroutine { continuation ->
        check(!disposed) { "Экран закрыт" }
        check(export == null && import == null) { "Системный диалог файла уже открыт" }
        import = continuation
        try {
            launch()
        } catch (error: Exception) {
            import = null
            continuation.resumeWithException(error)
        }
    }

    fun onExportResult(uri: Uri?) {
        val pending = export
        export = null
        if (pending?.isActive == true) pending.resume(uri)
    }

    fun onImportResult(uri: Uri?) {
        val pending = import
        import = null
        if (pending?.isActive == true) pending.resume(uri)
    }

    fun dispose() {
        disposed = true
        export?.cancel()
        import?.cancel()
        export = null
        import = null
    }
}
