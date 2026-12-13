package app.vdvoem.core.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import app.vdvoem.core.domain.time.Dates
import kotlinx.coroutines.flow.Flow

@Dao
interface CyclePeriodDao : PairOwnerDao {
    /** Tombstones нужны локальному объединению с legacy, а не синхронизации. */
    @Query(
        "SELECT * FROM cycle_periods " +
            "WHERE pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) " +
            "ORDER BY startEpochDay ASC, id ASC"
    )
    fun observePeriods(): Flow<List<CyclePeriodEntity>>

    @Query("SELECT * FROM cycle_periods WHERE pairId = :pairId ORDER BY startEpochDay ASC, id ASC")
    suspend fun periodsForPair(pairId: String): List<CyclePeriodEntity>

    @Query("SELECT * FROM cycle_periods WHERE id = :id LIMIT 1")
    suspend fun periodById(id: String): CyclePeriodEntity?

    @Query(
        "SELECT * FROM cycle_days WHERE pairId = :pairId AND deletedAt IS NULL AND period = 1 " +
            "ORDER BY dateMillis ASC, id ASC"
    )
    suspend fun legacyPeriodDays(pairId: String): List<CycleDayEntity>

    @Upsert
    suspend fun upsertPeriod(period: CyclePeriodEntity)

    /**
     * Чтение дубликатов/пересечений и запись — одна writer-транзакция Room.
     * Возвращает исходную строку при повторном создании того же активного периода.
     * Общие cycle_days не меняются даже при импорте или удалении legacy-периода.
     */
    @Transaction
    suspend fun saveLocalPeriod(period: CyclePeriodEntity, todayEpochDay: Int): CyclePeriodEntity {
        require(period.id.isNotEmpty()) { "A period ID is required" }
        val normalized = period.copy(pairId = normalizeLocalPairId(period.pairId))
        val existing = periodById(normalized.id)
        require(existing == null || existing.pairId == normalized.pairId) {
            "A period cannot move between pairs"
        }
        val records = periodsForPair(normalized.pairId)
        val legacy = legacyRuns(legacyPeriodDays(normalized.pairId), todayEpochDay)

        if (normalized.deletedAt != null) {
            val source = existing ?: legacy.firstOrNull { it.id == normalized.id }?.let {
                normalized.copy(startEpochDay = it.start, endEpochDay = null)
            }
            requireNotNull(source) { "Only an existing period or legacy start can be deleted" }
            val tombstone = source.copy(updatedAt = normalized.updatedAt, deletedAt = normalized.deletedAt)
            upsertPeriod(tombstone)
            return tombstone
        }

        require(normalized.startEpochDay <= todayEpochDay) { "A period cannot start in the future" }
        require(normalized.endEpochDay == null || normalized.endEpochDay >= normalized.startEpochDay) {
            "A period cannot end before its start"
        }
        require(normalized.endEpochDay == null || normalized.endEpochDay <= todayEpochDay) {
            "A period cannot end in the future"
        }

        val active = records.filter { it.deletedAt == null }
        val duplicate = active.firstOrNull {
            it.startEpochDay == normalized.startEpochDay && it.endEpochDay == normalized.endEpochDay
        }
        if (duplicate != null) {
            // Повтор создания — noop. Редактирование уже существующего UUID не
            // должно незаметно переключать форму на другую запись.
            require(existing == null || duplicate.id == normalized.id) { "Periods cannot overlap" }
            return duplicate
        }

        require(active.none { it.id != normalized.id && it.overlaps(normalized) }) {
            "Periods cannot overlap"
        }

        // Неизвестный конец занимает только старт; legacy сохраняет все известные
        // фактические дни. Уже импортированные/удалённые записи подавляют старый run.
        val end = normalized.endEpochDay ?: normalized.startEpochDay
        require(legacy.none { run ->
            val suppressed = records.any { it.id == run.id || it.startEpochDay == run.start }
            !suppressed && run.id != normalized.id &&
                normalized.startEpochDay <= run.end && run.start <= end
        }) { "A period overlaps legacy period days" }

        upsertPeriod(normalized)
        return normalized
    }
}

private fun CyclePeriodEntity.overlaps(other: CyclePeriodEntity): Boolean =
    startEpochDay <= (other.endEpochDay ?: other.startEpochDay) &&
        other.startEpochDay <= (endEpochDay ?: startEpochDay)

private data class LegacyPeriodRun(val id: String, val start: Int, val end: Int)

private fun legacyRuns(days: List<CycleDayEntity>, todayEpochDay: Int): List<LegacyPeriodRun> {
    // Тот же выбор первого UUID, что и в домене: при нескольких отметках одной
    // даты последняя версия выигрывает, равные updatedAt разрешаются по UUID.
    val dated = days.map { it to Dates.toLocalDate(it.dateMillis).toEpochDays() }
        .filter { (_, date) -> date in Int.MIN_VALUE.toLong()..todayEpochDay.toLong() }
        .groupBy({ it.second.toInt() }, { it.first })
        .map { (date, sameDay) ->
            sameDay.maxWith(compareBy<CycleDayEntity> { it.updatedAt }.thenBy { it.id }) to date
        }.sortedBy { it.second }
    val runs = mutableListOf<LegacyPeriodRun>()
    for ((day, date) in dated) {
        val previous = runs.lastOrNull()
        if (previous != null && date.toLong() == previous.end.toLong() + 1L) {
            runs[runs.lastIndex] = previous.copy(end = date)
        } else {
            runs += LegacyPeriodRun(day.id, date, date)
        }
    }
    return runs
}
