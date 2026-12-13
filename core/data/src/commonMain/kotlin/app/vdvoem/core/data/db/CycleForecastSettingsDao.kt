package app.vdvoem.core.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CycleForecastSettingsDao : PairOwnerDao {
    @Query(
        "SELECT * FROM cycle_forecast_settings WHERE deletedAt IS NULL " +
            "AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) " +
            "ORDER BY updatedAt DESC, id ASC LIMIT 1"
    )
    fun observeForecastSettings(): Flow<CycleForecastSettingsEntity?>

    @Query("SELECT * FROM cycle_forecast_settings WHERE pairId = :pairId ORDER BY updatedAt DESC, id ASC LIMIT 1")
    suspend fun forecastSettingsForPair(pairId: String): CycleForecastSettingsEntity?

    @Upsert
    suspend fun upsertForecastSettings(settings: CycleForecastSettingsEntity)

    /** Нули сохраняются буквально, повторная запись одной пары сохраняет прежний UUID. */
    @Transaction
    suspend fun saveLocalForecastSettings(settings: CycleForecastSettingsEntity) {
        require(settings.cycleLength >= 0 && settings.periodLength >= 0) {
            "Forecast lengths cannot be negative"
        }
        val pairId = normalizeLocalPairId(settings.pairId)
        val existing = forecastSettingsForPair(pairId)
        upsertForecastSettings(settings.copy(id = existing?.id ?: settings.id, pairId = pairId))
    }
}
