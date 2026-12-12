package app.vdvoem.core.data.settings

import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.preferencesDataStore
import app.vdvoem.core.domain.repository.ModuleSettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
/**
 * Локальное состояние модулей в DataStore.
 *
 * Модули не включаются и не выключаются: всё из APK доступно всегда. Хранится только набор
 * скрытых из навигации идентификаторов (`hidden_module_ids`) — по умолчанию набор пуст,
 * то есть видны все модули. Скрытие не удаляет данные: возврат галочки возвращает и модуль.
 *
 * Устаревший набор `enabled_module_ids` читается и пишется ради совместимости, но навигация
 * на него не опирается.
 *
 * Порядок модулей хранится одной строкой `module_order` через запятую: DataStore не гарантирует
 * порядок в наборе строк, а он здесь как раз и важен.
 */
class DataStoreModuleSettingsRepository(
    context: PlatformContext,
    private val defaultEnabledIds: Set<String>
 ) : ModuleSettingsRepository {

    private val modulePreferences = preferencesDataStore(context, "module_settings")

    private val storedPreferences: Flow<Preferences> = modulePreferences.data
        .catch { throwable ->
            if (throwable is IOException) {
                emit(emptyPreferences())
            } else {
                throw throwable
            }
        }

    override val hiddenIds: Flow<Set<String>> = storedPreferences
        .map { preferences -> preferences[KEY_HIDDEN].orEmpty() }

    override suspend fun setHidden(moduleId: String, hidden: Boolean) {
        modulePreferences.edit { preferences ->
            val current = preferences[KEY_HIDDEN].orEmpty()
            preferences[KEY_HIDDEN] = if (hidden) current + moduleId else current - moduleId
        }
    }

    override val enabledIds: Flow<Set<String>> = storedPreferences
        .map { preferences ->
            if (preferences[KEY_INITIALIZED] == true) {
                migrated(preferences)
            } else {
                defaultEnabledIds
            }
        }

    override suspend fun setEnabled(moduleId: String, enabled: Boolean) {
        modulePreferences.edit { preferences ->
            val current = if (preferences[KEY_INITIALIZED] == true) {
                migrated(preferences)
            } else {
                defaultEnabledIds
            }
            preferences[KEY_ENABLED] = if (enabled) current + moduleId else current - moduleId
            preferences[KEY_INITIALIZED] = true
            preferences[KEY_SCHEMA] = SCHEMA
        }
    }

    override val order: Flow<List<String>> = storedPreferences
        .map { preferences -> preferences[KEY_ORDER].parseOrder() }

    override suspend fun setOrder(ids: List<String>) {
        modulePreferences.edit { preferences ->
            preferences[KEY_ORDER] = ids
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(SEPARATOR)
        }
    }

    override val settings: Flow<Map<String, String>> = storedPreferences
        .map { preferences ->
            preferences.asMap()
                .mapNotNull { (key, value) ->
                    if (!key.name.startsWith(SETTINGS_PREFIX)) return@mapNotNull null
                    val moduleId = key.name.removePrefix(SETTINGS_PREFIX)
                    val json = value as? String ?: return@mapNotNull null
                    moduleId to json
                }
                .toMap()
        }

    override suspend fun setSettings(moduleId: String, json: String) {
        modulePreferences.edit { preferences ->
            preferences[stringPreferencesKey(SETTINGS_PREFIX + moduleId)] = json
        }
    }

    /** После смены состава модулей новые defaultEnabled-модули включаются один раз. */
    private fun migrated(preferences: Preferences): Set<String> {
        val stored = preferences[KEY_ENABLED] ?: emptySet()
        val schema = preferences[KEY_SCHEMA] ?: 0
        return if (schema < SCHEMA) stored + defaultEnabledIds else stored
    }

    private fun String?.parseOrder(): List<String> =
        this?.split(SEPARATOR)
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            .orEmpty()

    private companion object {
        /** Увеличивать при изменении набора модулей, чтобы новые включались у всех. */
        const val SCHEMA = 2

        /** Разделитель порядка: идентификаторы модулей — это route-подобные строки без запятых. */
        const val SEPARATOR = ","

        const val SETTINGS_PREFIX = "module_settings_"

        val KEY_ENABLED = stringSetPreferencesKey("enabled_module_ids")

        /** Скрытые из навигации модули; пусто — видны все. */
        val KEY_HIDDEN = stringSetPreferencesKey("hidden_module_ids")
        val KEY_INITIALIZED = booleanPreferencesKey("initialized")
        val KEY_SCHEMA = intPreferencesKey("modules_schema")
        val KEY_ORDER = stringPreferencesKey("module_order")
    }
}
