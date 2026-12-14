package app.vdvoem.core.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Отдельная таблица: общий перенос строк пары намеренно её не затрагивает. */
@Entity(
    tableName = "partner_preferences",
    indices = [Index(value = ["pairId", "ownerDeviceId"], unique = true)]
)
data class PartnerPreferencesEntity(
    @PrimaryKey val id: String,
    val pairId: String,
    val ownerDeviceId: String,
    // Размер одежды. Сохраняем исходный свободный текст v15 целиком.
    @ColumnInfo(defaultValue = "''") val sizes: String = "",
    @ColumnInfo(defaultValue = "''") val treats: String = "",
    @ColumnInfo(defaultValue = "''") val flowers: String = "",
    @ColumnInfo(defaultValue = "''") val fragrances: String = "",
    @ColumnInfo(defaultValue = "''") val avoid: String = "",
    @ColumnInfo(defaultValue = "''") val note: String = "",
    val updatedAt: Long,
    val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "1") val version: Long = 1,
    @ColumnInfo(defaultValue = "''") val shoeSize: String = "",
    @ColumnInfo(defaultValue = "''") val dislikedTreats: String = "",
    @ColumnInfo(defaultValue = "''") val dislikedFlowers: String = "",
    @ColumnInfo(defaultValue = "''") val dislikedFragrances: String = "",
    @ColumnInfo(defaultValue = "'{}'") val extra: String = "{}"
)

/** Доступ и LWW проверяет репозиторий внутри одной writer-транзакции. */
@Dao
interface PartnerPreferencesDao : PairOwnerDao {
    @Query("SELECT * FROM partner_preferences ORDER BY updatedAt DESC, id ASC")
    fun observePreferencesIncludingDeleted(): Flow<List<PartnerPreferencesEntity>>

    @Query("SELECT * FROM partner_preferences ORDER BY updatedAt DESC, id ASC")
    suspend fun allPreferencesIncludingDeleted(): List<PartnerPreferencesEntity>

    @Query("SELECT * FROM partner_preferences WHERE id = :id LIMIT 1")
    suspend fun preferenceById(id: String): PartnerPreferencesEntity?

    @Query("SELECT * FROM partner_preferences WHERE pairId = :pairId AND ownerDeviceId = :ownerDeviceId LIMIT 1")
    suspend fun preferenceForOwner(pairId: String, ownerDeviceId: String): PartnerPreferencesEntity?

    @Upsert
    suspend fun upsertPreference(preference: PartnerPreferencesEntity)

    @Query("DELETE FROM partner_preferences WHERE id = :id")
    suspend fun deletePreference(id: String)

    @Query("DELETE FROM partner_preferences WHERE ownerDeviceId <> :ownerDeviceId")
    suspend fun deleteForeignPreferences(ownerDeviceId: String)

    @Query("DELETE FROM partner_preferences WHERE ownerDeviceId = :ownerDeviceId AND id <> :id")
    suspend fun deleteOwnPreferencesExcept(ownerDeviceId: String, id: String)

    @Query("DELETE FROM partner_preferences WHERE ownerDeviceId <> :ownerDeviceId AND pairId <> :pairId")
    suspend fun deleteForeignPreferencesOutsidePair(ownerDeviceId: String, pairId: String)
}
