package app.vdvoem.core.data.settings

import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.preferencesDataStore
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.domain.settings.AppSettings
import app.vdvoem.core.domain.settings.AppSettingsRepository
import app.vdvoem.core.domain.settings.ThemeMode
import app.vdvoem.core.domain.settings.normalizedColorClipboard
import app.vdvoem.core.domain.settings.withRecentColor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
/** Кривой/старый JSON не должен ронять настройки — откатываемся к дефолтам. */
private val appearanceJson = Json { ignoreUnknownKeys = true }

class DataStoreAppSettingsRepository(
    context: PlatformContext
) : AppSettingsRepository {

    private val appSettingsDataStore = preferencesDataStore(context, "app_settings")

    override val settings: Flow<AppSettings> = appSettingsDataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { prefs ->
            AppSettings(
                themeMode = prefs[KEY_THEME_MODE]
                    ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
                    ?: ThemeMode.SYSTEM,
                dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: false,
                appearance = prefs[KEY_APPEARANCE]
                    ?.let { raw -> runCatching { appearanceJson.decodeFromString<AppearanceSettings>(raw) }.getOrNull() }
                    ?: AppearanceSettings(),
                colorClipboard = prefs[KEY_COLOR_CLIPBOARD]
                    ?.let { raw ->
                        runCatching {
                            appearanceJson.decodeFromString(ListSerializer(Long.serializer()), raw)
                                .normalizedColorClipboard()
                        }.getOrNull()
                    }
                    ?: emptyList()
            )
        }

    override suspend fun setThemeMode(mode: ThemeMode) {
        appSettingsDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        appSettingsDataStore.edit { prefs ->
            prefs[KEY_DYNAMIC_COLOR] = enabled
        }
    }

    override suspend fun setAppearance(appearance: AppearanceSettings) {
        appSettingsDataStore.edit { prefs ->
            prefs[KEY_APPEARANCE] = appearanceJson.encodeToString(AppearanceSettings.serializer(), appearance)
        }
    }

    override suspend fun addColorToClipboard(argb: Long) {
        appSettingsDataStore.edit { prefs ->
            val current = prefs[KEY_COLOR_CLIPBOARD]
                ?.let { raw ->
                    runCatching {
                        appearanceJson.decodeFromString(ListSerializer(Long.serializer()), raw)
                            .normalizedColorClipboard()
                    }.getOrNull()
                }
                ?: emptyList()
            prefs[KEY_COLOR_CLIPBOARD] = appearanceJson.encodeToString(
                ListSerializer(Long.serializer()),
                current.withRecentColor(argb)
            )
        }
    }

    private companion object {
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val KEY_APPEARANCE = stringPreferencesKey("appearance_json")
        val KEY_COLOR_CLIPBOARD = stringPreferencesKey("color_clipboard_json")
    }
}
