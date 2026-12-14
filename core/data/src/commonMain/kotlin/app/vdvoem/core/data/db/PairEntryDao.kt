package app.vdvoem.core.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "pair_entries", indices = [Index(value = ["kind", "pairId"])])
data class PairEntryEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val payload: String,
    val ownerDeviceId: String,
    val pairId: String,
    val parentId: String,
    val shared: Boolean,
    val updatedAt: Long,
    val version: Long,
    val deletedAt: Long?,
    val pending: Boolean,
    val attached: Boolean
)

@Dao
interface PairEntryDao : PairOwnerDao {
    @Query("SELECT * FROM pair_entries WHERE kind IN (:kinds) AND deletedAt IS NULL ORDER BY updatedAt DESC")
    fun observe(kinds: List<String>): Flow<List<PairEntryEntity>>

    @Query("SELECT * FROM pair_entries WHERE id = :id")
    suspend fun find(id: String): PairEntryEntity?

    @Query("SELECT * FROM pair_entries WHERE parentId = :id AND deletedAt IS NULL AND kind NOT LIKE 'parked:%'")
    suspend fun children(id: String): List<PairEntryEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM pair_entries WHERE pairId=:pair AND ownerDeviceId=:owner AND kind='quizStart' AND payload=:key AND deletedAt IS NULL)")
    suspend fun hasQuiz(pair: String, owner: String, key: String): Boolean

    @Query("DELETE FROM pair_entries WHERE kind='quizDraft' AND parentId=:start")
    suspend fun clearDraft(start: String)

    @Query("UPDATE pair_entries SET attached = 0, shared = 0, pending = 0 WHERE attached = 1 AND ownerDeviceId = :owner AND kind IN ('mood','support','homework') AND deletedAt IS NULL")
    suspend fun privatize(owner: String)

    // Отдельное пространство локальных типов. Сохраняем в том числе чужое авторство
    // совместных правок, отзывы и удаления, не меняя их представление для сервера.
    @Query("UPDATE pair_entries SET attached = 0, kind = 'parked:' || kind WHERE attached = 1 AND pending = 1 AND kind IN ('date','plan','topic')")
    suspend fun parkChanges()

    @Query("UPDATE pair_entries SET attached = 1, kind = substr(kind, 8) WHERE pairId = :pair AND kind IN ('parked:date','parked:plan','parked:topic')")
    suspend fun restoreChanges(pair: String)

    @Query("DELETE FROM pair_entries WHERE attached = 1")
    suspend fun clearAttached()

    @Query("UPDATE pair_entries SET pairId = :pair, attached = 1 WHERE attached = 0 AND pending = 1 AND shared = 1 AND ownerDeviceId = :owner AND kind NOT LIKE 'parked:%'")
    suspend fun attach(pair: String, owner: String)

    @Query("SELECT * FROM pair_entries WHERE pending = 1 AND pairId = :pair AND attached = 1 ORDER BY parentId, updatedAt")
    suspend fun pending(pair: String): List<PairEntryEntity>

    @Query("SELECT COUNT(*) FROM pair_entries WHERE pending = 1 AND (pairId = :pair OR (attached = 0 AND ownerDeviceId = :owner AND kind NOT LIKE 'parked:%'))")
    fun count(pair: String, owner: String): Flow<Int>

    @Upsert
    suspend fun put(row: PairEntryEntity)
}
