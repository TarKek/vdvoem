package app.vdvoem.core.sync

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import app.vdvoem.core.data.platform.PlatformContext
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.TimeUnit

actual fun createHttpEngine(): HttpClientEngine = OkHttp.create {
    config {
        pingInterval(20, TimeUnit.SECONDS)
        retryOnConnectionFailure(true)
    }
}

/**
 * AES-GCM vault backed by Android Keystore through EncryptedSharedPreferences.
 * The file is deliberately separate from DataStore so legacy sync_prefs remains readable.
 */
private class AndroidTokenVault(context: Context) : TokenVault {
    private val preferences = EncryptedSharedPreferences.create(
        "sync_secure_tokens",
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        context.applicationContext,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    override fun read(): String = preferences.getString(CURRENT_TOKEN, "").orEmpty()
    override fun write(token: String) {
        check(preferences.edit().putString(CURRENT_TOKEN, token).commit()) {
            "Не удалось сохранить токен синхронизации"
        }
    }
    override fun clear() {
        check(preferences.edit().remove(CURRENT_TOKEN).commit()) {
            "Не удалось удалить токен синхронизации"
        }
    }
    override fun readStaged(): String = preferences.getString(STAGED_TOKEN, "").orEmpty()
    override fun writeStaged(token: String) {
        check(preferences.edit().putString(STAGED_TOKEN, token).commit()) {
            "Не удалось сохранить токен создаваемой пары"
        }
    }
    override fun clearStaged() {
        check(preferences.edit().remove(STAGED_TOKEN).commit()) {
            "Не удалось удалить временный токен пары"
        }
    }

    override fun readPreferenceKey(): String = preferences.getString(PREFERENCE_KEY, "").orEmpty()
    override fun writePreferenceKey(key: String) {
        check(preferences.edit().putString(PREFERENCE_KEY, key).commit()) { "Не удалось сохранить ключ предпочтений" }
    }
    override fun clearPreferenceKey() {
        check(preferences.edit().remove(PREFERENCE_KEY).commit()) { "Не удалось удалить ключ предпочтений" }
    }

    private companion object {
        const val CURRENT_TOKEN = "device_token"
        const val STAGED_TOKEN = "pending_pair_device_token"
        const val PREFERENCE_KEY = "preference_identity_key"
    }
}

actual fun createTokenVault(context: PlatformContext): TokenVault = AndroidTokenVault(context)

actual fun createSyncScheduling(context: PlatformContext, engine: SyncEngine): SyncScheduling =
    SyncScheduler(context)
