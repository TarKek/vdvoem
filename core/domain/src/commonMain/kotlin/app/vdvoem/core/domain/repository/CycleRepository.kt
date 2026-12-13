package app.vdvoem.core.domain.repository

import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CyclePeriod
import app.vdvoem.core.domain.model.CycleSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Дни трекера цикла, локальные факты периодов и настройки пары.
 *
 * Дни и настройки сохраняют прежний общий обмен. Явные периоды остаются на
 * устройстве: запись через репозиторий не включает их в синхронизацию.
 */
interface CycleRepository {
    /** Дни без tombstone — для экрана. */
    fun observeDays(): Flow<List<CycleDay>>

    /** Включая удалённые: синку нужны tombstones. */
    fun observeDaysIncludingDeleted(): Flow<List<CycleDay>>

    /**
     * Локальные периоды текущей пары ВКЛЮЧАЯ tombstones: они подавляют старые
     * периоды из дней по совпадению UUID первого дня или даты начала.
     * Для отображения и расчётов удалённые записи отдельно отфильтровываются.
     */
    fun observePeriods(): Flow<List<CyclePeriod>> = flowOf(emptyList())

    fun observeSettings(): Flow<CycleSettings?>

    /** Локальные настройки прогноза (включая неизвестное значение 0) поверх legacy. */
    fun observeForecastSettings(): Flow<CycleSettings?> = observeSettings()

    fun observeSettingsIncludingDeleted(): Flow<List<CycleSettings>>

    suspend fun saveDay(day: CycleDay)

    /** Локальное создание/изменение; удаление — копия с заполненным deletedAt. */
    suspend fun savePeriod(period: CyclePeriod) {
        throw UnsupportedOperationException("Explicit cycle periods are not supported")
    }

    suspend fun saveSettings(settings: CycleSettings)

    /** Сохраняет локальное ожидание, не меняя общий sync-контракт настроек. */
    suspend fun saveForecastSettings(settings: CycleSettings) = saveSettings(settings)
}
