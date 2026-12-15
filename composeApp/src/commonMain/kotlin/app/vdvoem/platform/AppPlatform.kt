package app.vdvoem.platform

import androidx.compose.runtime.Composable
import app.vdvoem.update.UpdateInfo

/** Системные операции оболочки. Экраны, протокол бэкапа и правила остаются общими. */
interface AppPlatform {
    val versionName: String
    val supportsApkUpdates: Boolean
    suspend fun checkUpdate(): UpdateInfo?
    suspend fun downloadAndInstall(info: UpdateInfo): Boolean
    /** null — пользователь закрыл системный диалог. */
    suspend fun exportBackup(json: String): Boolean?
    suspend fun importBackup(): String?
    suspend fun partnerNotificationsAllowed(): Boolean
    fun openNotificationSettings()
    fun backgroundNotificationsSupported(): Boolean
    fun backgroundNotificationsEnabled(): Boolean
    fun requestBackgroundNotifications()
}

@Composable
expect fun rememberAppPlatform(): AppPlatform
