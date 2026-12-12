package app.vdvoem.core.data.repository

import app.vdvoem.core.data.db.CycleDayEntity
import app.vdvoem.core.data.db.CycleForecastSettingsDao
import app.vdvoem.core.data.db.CycleForecastSettingsEntity
import app.vdvoem.core.data.db.CyclePeriodDao
import app.vdvoem.core.data.db.CyclePeriodEntity
import app.vdvoem.core.data.db.PairEntity
import app.vdvoem.core.domain.time.Dates
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Проверяет production-тело DAO; реальные Room-транзакции требуют Android instrumentation. */
class CyclePeriodStorageTest {
    private val today = LocalDate(2026, 12, 12).toEpochDays().toInt()

    @Test
    fun `repeated range preserves first UUID timestamp and row count`() = runBlocking {
        val dao = MemoryPeriodDao()
        val first = record("original", 10, 14)
        dao.saveLocalPeriod(first, today)

        val saved = dao.saveLocalPeriod(first.copy(id = "retry", updatedAt = 99L), today)

        assertEquals(first, saved)
        assertEquals(listOf(first), dao.records.values.toList())
        assertEquals(1, dao.writes)
    }

    @Test
    fun `editing keeps UUID and tombstone keeps stored bounds`() = runBlocking {
        val dao = MemoryPeriodDao()
        val original = record("period", 10, 14)
        dao.saveLocalPeriod(original, today)
        val edited = original.copy(startEpochDay = 9, endEpochDay = 15, updatedAt = 2L)
        dao.saveLocalPeriod(edited, today)

        // Границы удаляемой записи берутся из БД, даже если форма уже устарела.
        dao.saveLocalPeriod(original.copy(updatedAt = 3L, deletedAt = 3L), today)

        assertEquals(listOf(edited.copy(updatedAt = 3L, deletedAt = 3L)), dao.records.values.toList())
    }

    @Test
    fun `editing onto another period cannot silently switch UUID`() = runBlocking {
        val dao = MemoryPeriodDao()
        val first = record("first", 10, 14)
        val second = record("second", 20, 24)
        dao.saveLocalPeriod(first, today)
        dao.saveLocalPeriod(second, today)

        rejects { dao.saveLocalPeriod(first.copy(startEpochDay = 20, endEpochDay = 24), today) }

        assertEquals(listOf(first, second), dao.records.values.toList())
    }

    @Test
    fun `unknown ends occupy only start and adjacency is allowed`() = runBlocking {
        val dao = MemoryPeriodDao()
        dao.saveLocalPeriod(record("old-open", 10), today)
        dao.saveLocalPeriod(record("new-open", 20), today)
        dao.saveLocalPeriod(record("closed", 21, 24), today)
        dao.saveLocalPeriod(record("adjacent", 25, 28), today)

        rejects { dao.saveLocalPeriod(record("intersecting", 24, 25), today) }
        rejects { dao.saveLocalPeriod(record("cover-open", 9, 11), today) }
        assertEquals(4, dao.records.size)
    }

    @Test
    fun `future and reversed dates never reach the upsert`() = runBlocking {
        val dao = MemoryPeriodDao()
        rejects { dao.saveLocalPeriod(record("future-start", today + 1), today) }
        rejects { dao.saveLocalPeriod(record("future-end", today - 1, today + 1), today) }
        rejects { dao.saveLocalPeriod(record("reversed", 15, 10), today) }

        assertEquals(0, dao.writes)
    }

    @Test
    fun `legacy run requires its first UUID for import or deletion and preserves shared days`() = runBlocking {
        val dao = MemoryPeriodDao()
        val days = listOf(day("first", 10), day("second", 11), day("third", 12))
        dao.days += days

        rejects { dao.saveLocalPeriod(record("unrelated", 10, 12), today) }
        rejects { dao.saveLocalPeriod(record("second", 11, 12), today) }
        dao.saveLocalPeriod(record("first", 9, 13), today)
        dao.saveLocalPeriod(record("first", 10).copy(updatedAt = 2L, deletedAt = 2L), today)

        assertEquals(days, dao.days)
        val tombstone = dao.records.getValue("first")
        assertEquals(9, tombstone.startEpochDay)
        assertEquals(13, tombstone.endEpochDay)
        assertEquals(2L, tombstone.deletedAt)
        // Даже при удалении отредактированного начала исходный run подавляется по UUID.
        dao.saveLocalPeriod(record("replacement", 10, 12), today)
        assertEquals(2, dao.records.size)
    }

    @Test
    fun `legacy tombstone can be the first explicit row and keeps unknown end`() = runBlocking {
        val dao = MemoryPeriodDao()
        dao.days += listOf(day("first", 10), day("second", 11))

        dao.saveLocalPeriod(record("first", 10, 11).copy(deletedAt = 2L), today)

        assertNull(dao.records.getValue("first").endEpochDay)
        assertEquals(2L, dao.records.getValue("first").deletedAt)
        rejects { dao.saveLocalPeriod(record("absent", 20).copy(deletedAt = 2L), today) }
        assertEquals(2, dao.days.size)
    }

    @Test
    fun `duplicate day uses latest legacy UUID consistently with domain`() = runBlocking {
        val dao = MemoryPeriodDao()
        dao.days += listOf(day("older", 10), day("newer", 10).copy(updatedAt = 2L), day("next", 11))

        rejects { dao.saveLocalPeriod(record("older", 10, 11), today) }
        dao.saveLocalPeriod(record("newer", 10, 11), today)

        assertEquals(setOf("newer"), dao.records.keys)
    }

    @Test
    fun `same range in another pair is independent but an existing UUID cannot be claimed`() = runBlocking {
        val dao = MemoryPeriodDao()
        dao.saveLocalPeriod(record("first", 10, 12), today)
        dao.saveLocalPeriod(record("other", 10, 12).copy(pairId = "other-pair"), today)

        rejects { dao.saveLocalPeriod(record("first", 20).copy(pairId = "other-pair"), today) }
        assertEquals(2, dao.records.size)
    }

    @Test
    fun `negative forecast lengths fail before saving`() = runBlocking {
        val dao = MemoryPeriodDao()
        val settings = CycleForecastSettingsEntity("settings", "pair", 0, 0, updatedAt = 1L)

        rejects { dao.saveLocalForecastSettings(settings.copy(cycleLength = -1)) }
        rejects { dao.saveLocalForecastSettings(settings.copy(periodLength = -1)) }

        assertEquals(0, dao.forecastWrites)
        assertNull(dao.forecastSettings)
    }

    @Test
    fun `zero and unusual positive forecast lengths preserve values and existing ID`() = runBlocking {
        val dao = MemoryPeriodDao()
        val unknown = CycleForecastSettingsEntity("settings", "pair", 0, 0, updatedAt = 1L)
        dao.saveLocalForecastSettings(unknown)
        assertEquals(unknown, dao.forecastSettings)

        val unusual = unknown.copy(cycleLength = Int.MAX_VALUE, periodLength = Int.MAX_VALUE, updatedAt = 2L)
        dao.saveLocalForecastSettings(unusual.copy(id = "retry"))

        assertEquals(unusual, dao.forecastSettings)
        assertEquals(2, dao.forecastWrites)
    }

    private fun record(id: String, start: Int, end: Int? = null) =
        CyclePeriodEntity(id, "pair", start, end, updatedAt = 1L)

    private fun day(id: String, date: Int) = CycleDayEntity(
        id = id,
        pairId = "pair",
        dateMillis = Dates.startOfDay(LocalDate.fromEpochDays(date)),
        period = true,
        updatedAt = 1L
    )

    private suspend fun rejects(block: suspend () -> Unit) {
        var rejected = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("The invalid write must fail", rejected)
    }

    private class MemoryPeriodDao : CyclePeriodDao, CycleForecastSettingsDao {
        val records = linkedMapOf<String, CyclePeriodEntity>()
        val days = mutableListOf<CycleDayEntity>()
        var writes = 0
        var forecastSettings: CycleForecastSettingsEntity? = null
        var forecastWrites = 0

        override fun observePeriods(): Flow<List<CyclePeriodEntity>> = flowOf(records.values.toList())
        override suspend fun periodsForPair(pairId: String) = records.values.filter { it.pairId == pairId }
        override suspend fun periodById(id: String) = records[id]
        override suspend fun legacyPeriodDays(pairId: String) =
            days.filter { it.pairId == pairId && it.period && it.deletedAt == null }
        override suspend fun upsertPeriod(period: CyclePeriodEntity) {
            writes++
            records[period.id] = period
        }

        override fun observeForecastSettings(): Flow<CycleForecastSettingsEntity?> = flowOf(forecastSettings)
        override suspend fun forecastSettingsForPair(pairId: String) = forecastSettings?.takeIf { it.pairId == pairId }
        override suspend fun upsertForecastSettings(settings: CycleForecastSettingsEntity) {
            forecastWrites++
            forecastSettings = settings
        }

        override suspend fun currentPair(): PairEntity? = null
        override suspend fun deleteOtherPairs(id: String) = Unit
        override suspend fun upsertPair(pair: PairEntity) = Unit
        override suspend fun reassignEvents(sourceId: String, targetId: String) = Unit
        override suspend fun reassignWishes(sourceId: String, targetId: String) = Unit
        override suspend fun reassignGifts(sourceId: String, targetId: String) = Unit
        override suspend fun reassignPokes(sourceId: String, targetId: String) = Unit
        override suspend fun reassignQuizScores(sourceId: String, targetId: String) = Unit
        override suspend fun reassignLessons(sourceId: String, targetId: String) = Unit
        override suspend fun reassignTasks(sourceId: String, targetId: String) = Unit
        override suspend fun reassignCycleDays(sourceId: String, targetId: String) = Unit
        override suspend fun reassignCyclePeriods(sourceId: String, targetId: String) = Unit
        override suspend fun reassignCycleSettings(sourceId: String, targetId: String) = Unit
        override suspend fun reassignCycleForecastSettings(sourceId: String, targetId: String) = Unit
        override suspend fun reassignDiaryEntries(sourceId: String, targetId: String) = Unit
        override suspend fun reassignDiaryReminders(sourceId: String, targetId: String) = Unit
    }
}
