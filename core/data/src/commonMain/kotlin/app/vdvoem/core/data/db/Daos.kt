package app.vdvoem.core.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import kotlinx.coroutines.flow.Flow

/** Общие операции выполняются в транзакции вызывающего DAO, в том числе при первой записи. */
interface PairOwnerDao {
    @Query("SELECT * FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1")
    suspend fun currentPair(): PairEntity?

    @Query("DELETE FROM pair WHERE id <> :id")
    suspend fun deleteOtherPairs(id: String)

    @Upsert
    suspend fun upsertPair(pair: PairEntity)

    @Query("UPDATE events SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignEvents(sourceId: String, targetId: String)

    @Query("UPDATE wishes SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignWishes(sourceId: String, targetId: String)

    @Query("UPDATE gifts SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignGifts(sourceId: String, targetId: String)

    @Query("UPDATE pokes SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignPokes(sourceId: String, targetId: String)

    @Query("UPDATE quiz_scores SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignQuizScores(sourceId: String, targetId: String)

    @Query("UPDATE lessons SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignLessons(sourceId: String, targetId: String)

    @Query("UPDATE tasks SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignTasks(sourceId: String, targetId: String)

    @Query("UPDATE cycle_days SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignCycleDays(sourceId: String, targetId: String)

    @Query("UPDATE cycle_periods SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignCyclePeriods(sourceId: String, targetId: String)

    @Query("UPDATE cycle_settings SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignCycleSettings(sourceId: String, targetId: String)

    @Query("UPDATE cycle_forecast_settings SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignCycleForecastSettings(sourceId: String, targetId: String)

    @Query("UPDATE diary_entries SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignDiaryEntries(sourceId: String, targetId: String)

    @Query("UPDATE diary_reminders SET pairId = :targetId WHERE pairId = :sourceId")
    suspend fun reassignDiaryReminders(sourceId: String, targetId: String)

    /** Не фильтруем tombstone и не меняем UUID, даты, полезную нагрузку или версии. */
    @Transaction
    suspend fun reassignPairRows(sourceId: String, targetId: String) {
        if (sourceId == targetId) return
        reassignEvents(sourceId, targetId)
        reassignWishes(sourceId, targetId)
        reassignGifts(sourceId, targetId)
        reassignPokes(sourceId, targetId)
        reassignQuizScores(sourceId, targetId)
        reassignLessons(sourceId, targetId)
        reassignTasks(sourceId, targetId)
        reassignCycleDays(sourceId, targetId)
        reassignCyclePeriods(sourceId, targetId)
        reassignCycleSettings(sourceId, targetId)
        reassignCycleForecastSettings(sourceId, targetId)
        reassignDiaryEntries(sourceId, targetId)
        reassignDiaryReminders(sourceId, targetId)
    }

    @Transaction
    suspend fun repairLocalPairRows(targetId: String) {
        require(targetId.isNotEmpty() && targetId != "local") { "A stable pair ID is required" }
        reassignPairRows("local", targetId)
        reassignPairRows("", targetId)
    }

    /** Возвращает существующую пару, не создавая профиль при простом открытии приложения. */
    @Transaction
    suspend fun currentPairWithRepair(): PairEntity? {
        val existing = currentPair() ?: return null
        if (existing.id.isEmpty() || existing.id == "local") return getOrCreateLocalPair()
        repairLocalPairRows(existing.id)
        return existing
    }

    @Transaction
    suspend fun getOrCreateLocalPair(): PairEntity {
        val existing = currentPair()
        val pair = if (existing != null && existing.id.isNotEmpty() && existing.id != "local") {
            existing
        } else {
            val id = randomUuid()
            val now = currentTimeMillis()
            val created = existing?.copy(id = id, pairId = id) ?: PairEntity(
                id = id,
                pairId = id,
                nameA = "Я",
                nameB = "Партнёр",
                sinceMillis = now,
                birthdayA = null,
                birthdayB = null,
                updatedAt = now
            )
            deleteOtherPairs(id)
            upsertPair(created)
            created
        }
        repairLocalPairRows(pair.id)
        return pair
    }

    /** Только прежние sentinel-значения: чужой произвольный pairId сохраняется. */
    @Transaction
    suspend fun normalizeLocalPairId(pairId: String): String =
        if (pairId.isEmpty() || pairId == "local") getOrCreateLocalPair().id else pairId
}

@Dao
interface PairDao : PairOwnerDao {
    @Query("SELECT * FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1")
    fun observe(): Flow<PairEntity?>

    @Transaction
    suspend fun current(): PairEntity? = currentPairWithRepair()

    @Transaction
    suspend fun replace(pair: PairEntity) {
        require(pair.deletedAt == null && pair.id.isNotEmpty() && pair.id != "local")
        deleteOtherPairs(pair.id)
        upsertPair(pair)
        repairLocalPairRows(pair.id)
    }

    @Transaction
    suspend fun promoteLocalPair(sourceId: String, replacement: PairEntity) {
        require(replacement.deletedAt == null && replacement.id.isNotEmpty() && replacement.id != "local")
        reassignPairRows(sourceId, replacement.id)
        replace(replacement)
    }
}

@Dao
interface EventDao : PairOwnerDao {
    @Query("SELECT * FROM events WHERE deletedAt IS NULL AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) ORDER BY dateMillis ASC")
    fun observeAll(): Flow<List<EventEntity>>

    @Query("SELECT * FROM events ORDER BY dateMillis ASC")
    fun observeAllIncludingDeleted(): Flow<List<EventEntity>>

    @Upsert
    suspend fun upsert(event: EventEntity)

    @Transaction
    suspend fun upsertLocal(event: EventEntity) {
        upsert(event.copy(pairId = normalizeLocalPairId(event.pairId)))
    }

    @Query("UPDATE events SET deletedAt = MAX(:now, updatedAt + 1), updatedAt = MAX(:now, updatedAt + 1) WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)
}

@Dao
interface WishDao : PairOwnerDao {
    @Query("SELECT * FROM wishes WHERE id = :id AND deletedAt IS NULL")
    suspend fun activeWish(id: String): WishEntity?

    @Query("SELECT * FROM wishes WHERE deletedAt IS NULL AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<WishEntity>>

    /** Включая tombstone: синку нужны удаления, интерфейсу — нет. */
    @Query("SELECT * FROM wishes ORDER BY updatedAt DESC")
    fun observeAllIncludingDeleted(): Flow<List<WishEntity>>

    @Upsert
    suspend fun upsert(wish: WishEntity)

    @Transaction
    suspend fun upsertLocal(wish: WishEntity) {
        upsert(wish.copy(pairId = normalizeLocalPairId(wish.pairId)))
    }

    @Query("UPDATE wishes SET deletedAt = MAX(:now, updatedAt + 1), updatedAt = MAX(:now, updatedAt + 1), experience = '', steps = '[]' WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)
}

@Dao
interface GiftDao : PairOwnerDao {
    @Query("SELECT * FROM gifts WHERE wish_id = :wishId AND pairId = :pairId")
    suspend fun linkedGifts(wishId: String, pairId: String): List<GiftEntity>

    @Query("SELECT * FROM gifts WHERE id = :id")
    suspend fun giftById(id: String): GiftEntity?

    @Query("SELECT * FROM gifts WHERE deletedAt IS NULL AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<GiftEntity>>

    /** Включая tombstone: синку нужны удаления, интерфейсу — нет. */
    @Query("SELECT * FROM gifts ORDER BY updatedAt DESC")
    fun observeAllIncludingDeleted(): Flow<List<GiftEntity>>

    @Upsert
    suspend fun upsert(gift: GiftEntity)

    @Transaction
    suspend fun upsertLocal(gift: GiftEntity) {
        val pairId = normalizeLocalPairId(gift.pairId)
        val previous = giftById(gift.id)
        if (previous != null && (previous.deletedAt != null || gift.deletedAt != null) &&
            gift.updatedAt <= previous.updatedAt) return
        val link = gift.wishId ?: previous?.takeIf { gift.deletedAt != null && it.pairId == pairId }?.wishId
        upsert(gift.copy(pairId = pairId, wishId = link))
        if (gift.deletedAt != null && link != null) {
            releaseReservation(link, pairId, gift.updatedAt, local = false)
        }
    }

    @Query("UPDATE gifts SET deletedAt = MAX(:now, updatedAt + 1), updatedAt = MAX(:now, updatedAt + 1) WHERE id = :id AND deletedAt IS NULL")
    suspend fun markGiftDeleted(id: String, now: Long): Int

    @Transaction
    suspend fun softDelete(id: String, now: Long) {
        if (markGiftDeleted(id, now) == 0) return
        val gift = giftById(id) ?: return
        gift.wishId?.let { releaseReservation(it, gift.pairId, gift.updatedAt, local = true) }
    }

    // При синхронизации старое удаление не отменяет более поздний резерв.
    @Query("""
        UPDATE wishes SET status = 'WANTED', updatedAt = MAX(:timestamp, updatedAt + 1)
        WHERE id = :wishId AND pairId = :pairId AND deletedAt IS NULL AND status = 'RESERVED'
          AND (:local OR updatedAt <= :timestamp)
          AND NOT EXISTS (SELECT 1 FROM gifts WHERE wish_id = :wishId AND pairId = :pairId AND deletedAt IS NULL)
    """)
    suspend fun releaseReservation(wishId: String, pairId: String, timestamp: Long, local: Boolean)
}

@Dao
interface PokeDao : PairOwnerDao {
    @Query("SELECT * FROM pokes WHERE deletedAt IS NULL AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PokeEntity>>

    @Query("SELECT * FROM pokes ORDER BY createdAt DESC")
    fun observeAllIncludingDeleted(): Flow<List<PokeEntity>>

    @Upsert
    suspend fun upsert(poke: PokeEntity)

    @Transaction
    suspend fun upsertLocal(poke: PokeEntity) {
        upsert(poke.copy(pairId = normalizeLocalPairId(poke.pairId)))
    }
}

@Dao
interface QuizScoreDao : PairOwnerDao {
    @Query("SELECT * FROM quiz_scores WHERE deletedAt IS NULL AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) ORDER BY passedAt DESC")
    fun observeAll(): Flow<List<QuizScoreEntity>>

    @Query("SELECT * FROM quiz_scores ORDER BY passedAt DESC")
    fun observeAllIncludingDeleted(): Flow<List<QuizScoreEntity>>

    @Upsert
    suspend fun upsert(score: QuizScoreEntity)

    @Transaction
    suspend fun upsertLocal(score: QuizScoreEntity) {
        upsert(score.copy(pairId = normalizeLocalPairId(score.pairId)))
    }
}

@Dao
interface LessonDao : PairOwnerDao {
    @Query("SELECT * FROM lessons WHERE deletedAt IS NULL AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) ORDER BY weekday, startMinute")
    fun observeAll(): Flow<List<LessonEntity>>

    @Query("SELECT * FROM lessons ORDER BY weekday, startMinute")
    fun observeAllIncludingDeleted(): Flow<List<LessonEntity>>

    @Upsert
    suspend fun upsert(lesson: LessonEntity)

    @Transaction
    suspend fun upsertLocal(lesson: LessonEntity) {
        upsert(lesson.copy(pairId = normalizeLocalPairId(lesson.pairId)))
    }

    @Query("UPDATE lessons SET deletedAt = MAX(:now, updatedAt + 1), updatedAt = MAX(:now, updatedAt + 1) WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)
}

@Dao
interface TaskDao : PairOwnerDao {
    @Query(
        "SELECT * FROM tasks WHERE deletedAt IS NULL " +
            "AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) " +
            "ORDER BY isCompleted ASC, CASE WHEN dueAt IS NULL THEN 1 ELSE 0 END, dueAt ASC, updatedAt DESC"
    )
    fun observeAll(): Flow<List<TaskEntity>>

    /** Включая tombstone: синку нужны удаления, экрану — нет. */
    @Query("SELECT * FROM tasks ORDER BY updatedAt DESC")
    fun observeAllIncludingDeleted(): Flow<List<TaskEntity>>

    @Upsert
    suspend fun upsert(task: TaskEntity)

    @Transaction
    suspend fun upsertLocal(task: TaskEntity) {
        upsert(task.copy(pairId = normalizeLocalPairId(task.pairId)))
    }

    @Query("UPDATE tasks SET deletedAt = MAX(:now, updatedAt + 1), updatedAt = MAX(:now, updatedAt + 1) WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)
}

@Dao
interface CycleDayDao : PairOwnerDao {
    @Query("SELECT * FROM cycle_days WHERE deletedAt IS NULL AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) ORDER BY dateMillis ASC")
    fun observeAll(): Flow<List<CycleDayEntity>>

    /** Включая tombstone: синку нужны удаления, экрану — нет. */
    @Query("SELECT * FROM cycle_days ORDER BY dateMillis ASC")
    fun observeAllIncludingDeleted(): Flow<List<CycleDayEntity>>

    @Upsert
    suspend fun upsert(day: CycleDayEntity)

    @Transaction
    suspend fun upsertLocal(day: CycleDayEntity) {
        upsert(day.copy(pairId = normalizeLocalPairId(day.pairId)))
    }

    @Query("UPDATE cycle_days SET deletedAt = MAX(:now, updatedAt + 1), updatedAt = MAX(:now, updatedAt + 1) WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)
}

@Dao
interface CycleSettingsDao : PairOwnerDao {
    @Query("SELECT * FROM cycle_settings WHERE deletedAt IS NULL AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) ORDER BY updatedAt DESC LIMIT 1")
    fun observe(): Flow<CycleSettingsEntity?>

    /** Включая tombstone: синку нужны удаления, экрану — нет. */
    @Query("SELECT * FROM cycle_settings ORDER BY updatedAt DESC")
    fun observeAllIncludingDeleted(): Flow<List<CycleSettingsEntity>>

    @Upsert
    suspend fun upsert(settings: CycleSettingsEntity)

    @Transaction
    suspend fun upsertLocal(settings: CycleSettingsEntity) {
        upsert(settings.copy(pairId = normalizeLocalPairId(settings.pairId)))
    }
}

@Dao
interface DiaryDao : PairOwnerDao {
    @Query("SELECT * FROM diary_entries WHERE deletedAt IS NULL AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) ORDER BY dateMillis DESC, updatedAt DESC")
    fun observeAll(): Flow<List<DiaryEntryEntity>>

    /** Включая tombstone: синку нужны удаления, экрану — нет. */
    @Query("SELECT * FROM diary_entries ORDER BY dateMillis DESC, updatedAt DESC")
    fun observeAllIncludingDeleted(): Flow<List<DiaryEntryEntity>>

    @Upsert
    suspend fun upsert(entry: DiaryEntryEntity)

    @Transaction
    suspend fun upsertLocal(entry: DiaryEntryEntity) {
        upsert(entry.copy(pairId = normalizeLocalPairId(entry.pairId)))
    }

    @Query("UPDATE diary_entries SET deletedAt = MAX(:now, updatedAt + 1), updatedAt = MAX(:now, updatedAt + 1) WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)
}

/**
 * Напоминания дневника.
 *
 * [observeAll] отдаёт только активные (не удалённые и не выполненные) текущей пары:
 * выполненные исчезают с экрана. Синку и копии нужен [observeAllIncludingDeleted].
 */
@Dao
interface DiaryReminderDao : PairOwnerDao {
    @Query("SELECT * FROM diary_reminders WHERE deletedAt IS NULL AND doneAt IS NULL AND pairId = (SELECT id FROM pair WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1) ORDER BY remindAt ASC")
    fun observeAll(): Flow<List<DiaryReminderEntity>>

    /** Включая выполненные и tombstone: синку и резервной копии нужны все строки. */
    @Query("SELECT * FROM diary_reminders ORDER BY remindAt ASC")
    fun observeAllIncludingDeleted(): Flow<List<DiaryReminderEntity>>

    @Upsert
    suspend fun upsert(reminder: DiaryReminderEntity)

    @Transaction
    suspend fun upsertLocal(reminder: DiaryReminderEntity) {
        upsert(reminder.copy(pairId = normalizeLocalPairId(reminder.pairId)))
    }

    @Query("UPDATE diary_reminders SET doneAt = :doneAt, updatedAt = MAX(:now, updatedAt + 1) WHERE id = :id")
    suspend fun setDone(id: String, doneAt: Long?, now: Long)

    @Query("UPDATE diary_reminders SET deletedAt = MAX(:now, updatedAt + 1), updatedAt = MAX(:now, updatedAt + 1) WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)
}
