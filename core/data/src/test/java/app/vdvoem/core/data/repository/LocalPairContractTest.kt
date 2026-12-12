package app.vdvoem.core.data.repository

import app.vdvoem.core.data.db.EventDao
import app.vdvoem.core.data.db.EventEntity
import app.vdvoem.core.data.db.PairDao
import app.vdvoem.core.data.db.PairEntity
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.repository.PairRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** Контракты репозиториев/DAO defaults; SQL и rollback отдельно проверяются host SQLite harness. */
class LocalPairContractTest {
    @Test
    fun `first event gets a stable local pair before it is saved and becomes visible`() = runBlocking {
        val dao = MemoryPairEventDao()
        val calendar = RoomCalendarRepository(dao)
        val pairs = RoomPairRepository(dao)
        val event = CalendarEvent("event", "local", "Встреча", 123L, updatedAt = 456L)

        calendar.upsert(event)

        val pair = pairs.current()!!
        assertEquals(pair.id, UUID.fromString(pair.id).toString())
        assertEquals("Я", pair.nameA)
        assertEquals("Партнёр", pair.nameB)
        assertEquals(listOf(event.copy(pairId = pair.id)), calendar.observeEvents().first())
        assertEquals(pair, pairs.getOrCreateLocal())
        calendar.upsert(event.copy(id = "second", pairId = ""))
        assertEquals(setOf(pair.id), calendar.observeEvents().first().map { it.pairId }.toSet())
    }

    @Test
    fun `empty profile reads do not create a fictional pair`() = runBlocking {
        val dao = MemoryPairEventDao()
        val pairs = RoomPairRepository(dao)

        assertNull(pairs.observe().first())
        assertNull(pairs.current())
        assertNull(dao.profile)
    }

    @Test
    fun `reading an existing pair repairs only exact sentinels and keeps tombstones`() = runBlocking {
        val dao = MemoryPairEventDao()
        val pairs = RoomPairRepository(dao)
        val profile = Pair("pair-A", "Анна", "Борис", 1L, updatedAt = 2L)
        pairs.save(profile)
        for (owner in listOf("local", "", "pair-B", " ")) {
            dao.upsert(EventEntity("event-$owner", owner, "Встреча", 3L, false, 4L, 5L))
        }

        assertEquals(profile, pairs.observe().first())
        assertEquals(listOf("pair-A", "pair-A", "pair-B", " "), dao.events.values.map { it.pairId })
        assertTrue(dao.events.values.all { it.updatedAt == 4L && it.deletedAt == 5L })
        assertEquals(4, dao.events.size)
    }

    @Test
    fun `saving existing pair repairs sentinels but does not claim another pair`() = runBlocking {
        val dao = MemoryPairEventDao()
        dao.upsert(EventEntity("local-event", "local", "Встреча", 3L, false, 4L))
        dao.upsert(EventEntity("other-event", "pair-B", "Чужое", 3L, false, 4L))
        val pairs = RoomPairRepository(dao)
        val profile = Pair("pair-A", "Анна", "Борис", 1L, updatedAt = 2L)

        pairs.save(profile)

        assertEquals("pair-A", dao.events.getValue("local-event").pairId)
        assertEquals("pair-B", dao.events.getValue("other-event").pairId)
        assertEquals(profile, pairs.current())
    }

    @Test
    fun `explicit other pair IDs stay unchanged without creating a current profile`() = runBlocking {
        val dao = MemoryPairEventDao()
        val calendar = RoomCalendarRepository(dao)
        val event = CalendarEvent("event-B", "pair-B", "Встреча", 1L, updatedAt = 2L)

        calendar.upsert(event)

        assertEquals(listOf(event), calendar.observeEventsIncludingDeleted().first())
        assertTrue(calendar.observeEvents().first().isEmpty())
        assertNull(dao.profile)
    }

    @Test
    fun `an existing current pair does not adopt writes for another explicit pair`() = runBlocking {
        val dao = MemoryPairEventDao()
        val pairs = RoomPairRepository(dao)
        val profile = Pair("pair-A", "Анна", "Борис", 1L, updatedAt = 2L)
        pairs.save(profile)
        val calendar = RoomCalendarRepository(dao)
        val event = CalendarEvent("event-B", "pair-B", "Встреча", 3L, updatedAt = 4L)

        calendar.upsert(event)

        assertEquals(listOf(event), calendar.observeEventsIncludingDeleted().first())
        assertTrue(calendar.observeEvents().first().isEmpty())
        assertEquals(profile, pairs.current())
    }

    @Test
    fun `legacy sentinel profile is assigned a UUID while preserving profile fields`() = runBlocking {
        val dao = MemoryPairEventDao()
        dao.profile = PairEntity("local", "local", "Анна", "Борис", 1L, 2L, 3L, 4L)
        dao.upsert(EventEntity("event", "local", "Встреча", 5L, false, 6L, 7L))

        val profile = RoomPairRepository(dao).current()!!

        assertEquals(profile.id, UUID.fromString(profile.id).toString())
        assertEquals(Pair(profile.id, "Анна", "Борис", 1L, 2L, 3L, 4L), profile)
        assertEquals(profile.id, dao.events.getValue("event").pairId)
    }

    @Test
    fun `profile editor saves the existing ID and keeps its shared records visible`() = runBlocking {
        val dao = MemoryPairEventDao()
        val pairs = RoomPairRepository(dao)
        val calendar = RoomCalendarRepository(dao)
        calendar.upsert(CalendarEvent("event", "local", "Встреча", 1L, updatedAt = 2L))
        val existing = pairs.current()!!
        val edited = existing.copy(nameA = "Анна", nameB = "Борис", birthdayA = 3L, updatedAt = 4L)

        pairs.save(edited)

        assertEquals(edited, pairs.current())
        assertEquals(existing.id, pairs.getOrCreateLocal().id)
        assertEquals(listOf(existing.id), calendar.observeEvents().first().map { it.pairId })
    }

    @Test
    fun `promotion replaces the profile and retains IDs dates and deletion state`() = runBlocking {
        val dao = MemoryPairEventDao()
        val pairs = RoomPairRepository(dao)
        val source = pairs.getOrCreateLocal()
        val event = EventEntity("event", source.id, "Встреча", 3L, false, 4L, 5L)
        dao.upsert(event)
        dao.upsert(event.copy(id = "unrelated", pairId = "pair-C"))
        val replacement = source.copy(id = "pair-B", nameA = "Анна", updatedAt = 6L)

        pairs.promoteLocalPair(source.id, replacement)

        assertEquals(replacement, pairs.current())
        assertEquals(event.copy(pairId = "pair-B"), dao.events.getValue(event.id))
        assertEquals("pair-C", dao.events.getValue("unrelated").pairId)
    }

    @Test
    fun `fake default serializes concurrent local creation and preserves an existing profile`() = runBlocking {
        val pairs = SimplePairRepository()
        val results = coroutineScope {
            List(32) { async(Dispatchers.Default) { pairs.getOrCreateLocal() } }.awaitAll()
        }

        assertEquals(1, results.map { it.id }.toSet().size)
        assertEquals(1, pairs.saves)
        val pair = results.first()
        assertEquals(pair.id, UUID.fromString(pair.id).toString())
        assertEquals(pair, pairs.current())
        assertTrue(pair.updatedAt > 0L)
        val existing = pair.copy(nameA = "Анна", nameB = "Борис", birthdayA = 10L)
        pairs.save(existing)
        assertEquals(existing, pairs.getOrCreateLocal())
    }

    @Test
    fun `default promotion is explicitly unsupported and never silently saves`() = runBlocking {
        val pairs = SimplePairRepository()
        val original = pairs.getOrCreateLocal()
        var unsupported = false
        try {
            pairs.promoteLocalPair(original.id, original.copy(id = "pair-B"))
        } catch (_: UnsupportedOperationException) {
            unsupported = true
        }

        assertTrue(unsupported)
        assertEquals(original, pairs.current())
        assertEquals(1, pairs.saves)
    }

    private class SimplePairRepository : PairRepository {
        private val state = MutableStateFlow<Pair?>(null)
        var saves = 0
        override fun observe(): Flow<Pair?> = state
        override suspend fun current(): Pair? {
            yield()
            return state.value
        }
        override suspend fun save(pair: Pair) {
            yield()
            saves++
            state.value = pair
        }
    }

    /** Хранилище контракта без Room: транзакционные границы проверяет SQL harness и KSP. */
    private class MemoryPairEventDao : PairDao, EventDao {
        var profile: PairEntity? = null
        val events = linkedMapOf<String, EventEntity>()
        override fun observe(): Flow<PairEntity?> = MutableStateFlow(profile)
        override suspend fun currentPair(): PairEntity? = profile
        override suspend fun deleteOtherPairs(id: String) {
            if (profile?.id != id) profile = null
        }
        override suspend fun upsertPair(pair: PairEntity) { profile = pair }
        override fun observeAll(): Flow<List<EventEntity>> = MutableStateFlow(
            events.values.filter { it.pairId == profile?.id && it.deletedAt == null }
        )
        override fun observeAllIncludingDeleted(): Flow<List<EventEntity>> = MutableStateFlow(events.values.toList())
        override suspend fun upsert(event: EventEntity) {
            events[event.id] = event
        }
        override suspend fun softDelete(id: String, now: Long) {
            events[id]?.let { events[id] = it.copy(updatedAt = now, deletedAt = now) }
        }
        override suspend fun reassignEvents(sourceId: String, targetId: String) {
            events.replaceAll { _, event -> if (event.pairId == sourceId) event.copy(pairId = targetId) else event }
        }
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
