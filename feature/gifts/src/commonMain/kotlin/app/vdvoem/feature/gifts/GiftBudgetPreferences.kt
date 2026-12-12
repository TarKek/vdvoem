package app.vdvoem.feature.gifts

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CancellationException

/**
 * Годовой бюджет на подарки в DataStore модуля.
 *
 * Отдельный файл `gift_budget`, чтобы настройка модуля не смешивалась с чужими
 * и не требовала правок ядра.
 */
class GiftBudgetPreferences(context: PlatformContext) {

    private val dataStore = preferencesDataStore(context, "gift_budget")

    /** `null` — бюджет не задан. */
    val budget: Flow<Long?> = dataStore.data
        .catch { throwable ->
            if (throwable is Exception) {
                if (throwable is CancellationException) throw throwable
                emit(emptyPreferences())
            } else {
                throw throwable
            }
        }
        .map { preferences -> preferences[KEY_YEARLY_BUDGET]?.takeIf { it > 0L } }

    suspend fun setBudget(value: Long?) {
        dataStore.edit { preferences ->
            if (value == null || value <= 0L) {
                preferences.remove(KEY_YEARLY_BUDGET)
            } else {
                preferences[KEY_YEARLY_BUDGET] = value
            }
        }
    }

    private companion object {
        val KEY_YEARLY_BUDGET = longPreferencesKey("yearly_budget")
    }
}
