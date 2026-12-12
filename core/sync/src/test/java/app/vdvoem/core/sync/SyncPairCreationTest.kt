package app.vdvoem.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.model.Flow as PeriodFlow
import app.vdvoem.core.domain.model.Gift
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.SharedTask
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.repository.CycleRepository
import app.vdvoem.core.domain.repository.DiaryReminderRepository
import app.vdvoem.core.domain.repository.DiaryRepository
import app.vdvoem.core.domain.repository.GiftRepository
import app.vdvoem.core.domain.repository.LessonRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.repository.PokeRepository
import app.vdvoem.core.domain.repository.QuizScoreRepository
import app.vdvoem.core.domain.repository.TaskRepository
import app.vdvoem.core.domain.repository.WishRepository
import java.io.IOException
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketException
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class SyncPairCreationTest {

    @Test
    fun `first local promotion keeps cycle data and tombstones while stripping outgoing deleted payload`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            fixture.seedCycleRecords()
            val original = fixture.cycle.observeDaysIncludingDeleted().first()
            val originalSettings = fixture.cycle.observeSettingsIncludingDeleted().first()

            assertIs<SyncResult.Success>(fixture.controller.createPair("Анна", "Виктор"))

            assertEquals(original.map { it.copy(pairId = SERVER_PAIR) }, fixture.cycle.observeDaysIncludingDeleted().first())
            assertEquals(originalSettings.map { it.copy(pairId = SERVER_PAIR) }, fixture.cycle.observeSettingsIncludingDeleted().first())
            val outgoing = fixture.pushes.single()
            assertEquals(setOf("cycle-active", "cycle-deleted"), outgoing.cycleDays.map { it.id }.toSet())
            assertEquals("Нужен отдых", outgoing.cycleDays.single { it.id == "cycle-active" }.note)
            assertEquals("", outgoing.cycleDays.single { it.id == "cycle-deleted" }.note)
        }
    }

    @Test
    fun `leave then create retains old cycle and group rows under the old scope and never sends them`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            fixture.seedCycleRecords()
            fixture.settings.saveCredentials(LOCAL_PAIR, "old-device-token", "OLD")
            val oldDays = fixture.cycle.observeDaysIncludingDeleted().first()
            val oldSettings = fixture.cycle.observeSettingsIncludingDeleted().first()
            fixture.beforePromotion = { error("A former server pair must never be promoted") }

            fixture.controller.leavePair()
            assertIs<SyncResult.Success>(fixture.controller.createPair("Анна", "Виктор"))

            assertEquals(SERVER_PAIR, fixture.pairs.current()?.id)
            assertEquals(oldDays, fixture.cycle.observeDaysIncludingDeleted().first())
            assertEquals(oldSettings, fixture.cycle.observeSettingsIncludingDeleted().first())
            assertTrue(fixture.cycle.observeDays().first().isEmpty())
            assertNull(fixture.cycle.observeSettings().first())
            assertEquals(listOf(LOCAL_PAIR, LOCAL_PAIR, LOCAL_PAIR, LOCAL_PAIR), fixture.recordPairIds())
            assertTrue(fixture.visibleIds().isEmpty())
            val outgoing = fixture.pushes.single()
            assertEquals(1, outgoing.size)
            assertEquals(SERVER_PAIR, outgoing.pair?.id)
        }
    }

    @Test
    fun `failed leave still protects old history and profile replacement failure is retryable`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            fixture.seedCycleRecords()
            fixture.settings.saveCredentials(LOCAL_PAIR, "old-device-token", "OLD")
            val oldDays = fixture.cycle.observeDaysIncludingDeleted().first()
            fixture.leaveError = true

            assertFailsWith<SyncException> { fixture.controller.leavePair() }
            assertTrue(fixture.settings.wasServerPair(LOCAL_PAIR))
            fixture.beforeSave = { error("Room write failed") }
            assertIs<SyncResult.Error>(fixture.controller.createPair("Анна", "Виктор"))
            assertEquals(1, fixture.createRequests)
            assertTrue(fixture.pushes.isEmpty())
            assertEquals(LOCAL_PAIR, fixture.pairs.current()?.id)

            fixture.beforeSave = null
            assertIs<SyncResult.Success>(fixture.controller.createPair("Анна", "Виктор"))

            assertEquals(1, fixture.createRequests)
            assertEquals(oldDays, fixture.cycle.observeDaysIncludingDeleted().first())
            assertTrue(fixture.pushes.single().cycleDays.isEmpty())
            assertTrue(fixture.pushes.single().cycleSettings.isEmpty())
        }
    }

    @Test
    fun `failed credentials write after protected profile replacement replays without moving old history`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            fixture.seedCycleRecords()
            fixture.settings.saveCredentials(LOCAL_PAIR, "old-device-token", "OLD")
            fixture.controller.leavePair()
            val oldDays = fixture.cycle.observeDaysIncludingDeleted().first()
            fixture.afterSave = { fixture.preferences.writeError = IOException("Preferences write failed") }

            assertIs<SyncResult.Error>(fixture.controller.createPair("Анна", "Виктор"))
            assertEquals(SERVER_PAIR, fixture.pairs.current()?.id)
            assertEquals(oldDays, fixture.cycle.observeDaysIncludingDeleted().first())
            assertTrue(fixture.pushes.isEmpty())

            fixture.preferences.writeError = null
            fixture.afterSave = null
            assertIs<SyncResult.Success>(fixture.controller.createPair("Анна", "Виктор"))

            assertEquals(1, fixture.createRequests)
            assertEquals(oldDays, fixture.cycle.observeDaysIncludingDeleted().first())
            assertEquals(1, fixture.pushes.single().size)
        }
    }

    @Test
    fun `creating a server pair keeps local records visible and sends them with the new pair id`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()

            val result = fixture.controller.createPair(
                nameA = "Анна",
                nameB = "Виктор",
                sinceMillis = 100,
                birthdayA = 200,
                birthdayB = 300
            )

            assertIs<SyncResult.Success>(result)
            assertEquals(SERVER_PAIR, fixture.pairs.current()?.id)
            assertEquals(listOf("event", "wish", "gift", "task"), fixture.visibleIds())
            assertEquals(listOf("event", "wish", "gift", "task"), fixture.visibleAtFirstPull)
            val pair = fixture.pairs.current()!!
            assertEquals("Анна", pair.nameA)
            assertEquals("Виктор", pair.nameB)
            assertEquals(100L, pair.sinceMillis)
            assertEquals(200L, pair.birthdayA)
            assertEquals(300L, pair.birthdayB)
            val sent = fixture.pushes.single()
            assertEquals(listOf("event"), sent.events.map { it.id })
            assertEquals(listOf("wish"), sent.wishes.map { it.id })
            assertEquals(listOf("gift"), sent.gifts.map { it.id })
            assertEquals(listOf("task"), sent.tasks.map { it.id })
            assertEquals(
                listOf(SERVER_PAIR, SERVER_PAIR, SERVER_PAIR, SERVER_PAIR),
                listOf(sent.events.single().pairId, sent.wishes.single().pairId,
                    sent.gifts.single().pairId, sent.tasks.single().pairId)
            )
            assertEquals("wish", sent.gifts.single().wishId)
            assertEquals(7L, sent.tasks.single().version)
            assertNull(fixture.settings.pendingPairCreation())
        }
    }

    @Test
    fun `joining an existing pair does not move or send records from the local pair`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()

            assertIs<SyncResult.Success>(fixture.controller.joinPair("ABCD"))

            assertEquals(SERVER_PAIR, fixture.pairs.current()?.id)
            assertEquals(emptyList(), fixture.visibleIds())
            assertEquals(List(4) { LOCAL_PAIR }, fixture.recordPairIds())
            assertTrue(fixture.pushes.isEmpty())
            assertNull(fixture.settings.pendingPairCreation())
        }
    }

    @Test
    fun `joining an older server pair selects its profile without moving or sending the previous pair records`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            fixture.pairs.save(fixture.pairs.current()!!.copy(updatedAt = 500L))

            assertIs<SyncResult.Success>(fixture.controller.joinPair("ABCD"))

            val selected = fixture.pairs.current()!!
            assertEquals(SERVER_PAIR, selected.id)
            assertEquals(50L, selected.updatedAt)
            assertEquals("Анна", selected.nameA)
            assertEquals("Виктор", selected.nameB)
            assertEquals(emptyList(), fixture.visibleIds())
            assertEquals(List(4) { LOCAL_PAIR }, fixture.recordPairIds())
            assertTrue(fixture.pushes.isEmpty())
        }
    }

    @Test
    fun `failed creation keeps the original profile and local records`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            fixture.createError = true

            assertIs<SyncResult.Error>(fixture.controller.createPair("Анна", "Виктор"))

            assertEquals(LOCAL_PAIR, fixture.pairs.current()?.id)
            assertEquals(listOf("event", "wish", "gift", "task"), fixture.visibleIds())
            assertEquals("", fixture.settings.current().pairId)
            assertNull(fixture.visibleAtFirstPull)
            assertNull(fixture.settings.pendingPairCreation())
        }
    }

    @Test
    fun `a credential write failure is reported and the next sync completes the saved transition`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            fixture.afterPromotion = { fixture.preferences.writeError = IOException("disk full") }

            assertIs<SyncResult.Error>(fixture.controller.createPair("Анна", "Виктор", 100))

            assertEquals(SERVER_PAIR, fixture.pairs.current()?.id)
            assertEquals(listOf("event", "wish", "gift", "task"), fixture.visibleIds())
            assertEquals("", fixture.settings.current().pairId)
            assertEquals(SERVER_PAIR, fixture.settings.pendingPairCreation()?.credentials?.pairId)
            assertNull(fixture.visibleAtFirstPull)

            fixture.preferences.writeError = null
            assertIs<SyncResult.Success>(fixture.engine.syncOnce())

            assertEquals(SERVER_PAIR, fixture.settings.current().pairId)
            assertEquals(listOf("event"), fixture.pushes.single().events.map { it.id })
            assertNull(fixture.settings.pendingPairCreation())
            assertEquals(1, fixture.createRequests)
        }
    }

    @Test
    fun `journal write failure leaves the source profile and records unchanged`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            fixture.preferences.writeError = IOException("disk full")

            assertIs<SyncResult.Error>(fixture.controller.createPair("Анна", "Виктор"))

            assertEquals(LOCAL_PAIR, fixture.pairs.current()?.id)
            assertEquals(listOf("event", "wish", "gift", "task"), fixture.visibleIds())
            assertEquals(List(4) { LOCAL_PAIR }, fixture.recordPairIds())
            assertEquals("", fixture.settings.current().pairId)
            assertNull(fixture.settings.pendingPairCreation())
            assertNull(fixture.visibleAtFirstPull)
        }
    }

    @Test
    fun `failed atomic promotion leaves the source visible and create retry resumes without another server pair`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            fixture.beforePromotion = { throw IOException("Room transaction failed") }

            assertIs<SyncResult.Error>(fixture.controller.createPair("Анна", "Виктор", 100))

            assertEquals(LOCAL_PAIR, fixture.pairs.current()?.id)
            assertEquals(List(4) { LOCAL_PAIR }, fixture.recordPairIds())
            assertEquals("", fixture.settings.current().pairId)
            assertNull(fixture.visibleAtFirstPull)

            fixture.beforePromotion = null
            assertIs<SyncResult.Success>(fixture.controller.createPair("Анна", "Виктор", 100))

            assertEquals(1, fixture.createRequests)
            assertEquals(listOf("event", "wish", "gift", "task"), fixture.visibleIds())
            assertEquals(List(4) { SERVER_PAIR }, fixture.recordPairIds())
        }
    }

    @Test
    fun `join refuses an unfinished creation without promoting its local records`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            fixture.beforePromotion = { throw IOException("Room transaction failed") }
            assertIs<SyncResult.Error>(fixture.controller.createPair("Анна", "Виктор", 100))
            fixture.beforePromotion = null

            assertIs<SyncResult.Error>(fixture.controller.joinPair("ABCD"))

            assertEquals(LOCAL_PAIR, fixture.pairs.current()?.id)
            assertEquals(List(4) { LOCAL_PAIR }, fixture.recordPairIds())
            assertEquals("", fixture.settings.current().pairId)
            assertNull(fixture.visibleAtFirstPull)
        }
    }

    @Test
    fun `cancelling during promotion completes the transition before releasing the engine mutex`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            fixture.beforePromotion = { entered.complete(Unit); release.await() }
            val creation = async { fixture.controller.createPair("Анна", "Виктор", 100) }
            withTimeout(5_000) { entered.await() }

            creation.cancel()
            release.complete(Unit)
            try {
                creation.await()
                error("Cancellation must reach the caller")
            } catch (_: CancellationException) {
                // Операция завершает локальный переход, затем передаёт отмену вызывающему.
            }

            assertEquals(SERVER_PAIR, fixture.pairs.current()?.id)
            assertEquals(SERVER_PAIR, fixture.settings.current().pairId)
            assertEquals(List(4) { SERVER_PAIR }, fixture.recordPairIds())
            assertNull(fixture.settings.pendingPairCreation())
            assertNull(fixture.visibleAtFirstPull)
        }
    }

    @Test
    fun `concurrent sync cannot pull with old credentials while local promotion is in progress`() = runBlocking {
        PairSyncFixture().use { fixture ->
            fixture.seedLocalRecords()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            fixture.beforePromotion = { entered.complete(Unit); release.await() }
            val creation = async { fixture.controller.createPair("Анна", "Виктор", 100) }
            withTimeout(5_000) { entered.await() }
            val sync = async(start = CoroutineStart.UNDISPATCHED) { fixture.engine.syncOnce() }

            assertNull(fixture.visibleAtFirstPull)
            assertEquals("", fixture.settings.current().pairId)
            release.complete(Unit)
            assertIs<SyncResult.Success>(withTimeout(5_000) { creation.await() })
            assertIs<SyncResult.Success>(withTimeout(5_000) { sync.await() })
            assertEquals(listOf("event", "wish", "gift", "task"), fixture.visibleAtFirstPull)
            assertEquals(List(4) { SERVER_PAIR }, fixture.recordPairIds())
        }
    }
}

private const val LOCAL_PAIR = "local-pair"
private const val SERVER_PAIR = "server-pair"

private class PairSyncFixture : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val preferences = MemorySyncPreferences()
    val settings = SyncSettingsStore(preferences, InMemoryTokenVault())
    private val records = MemoryPairRecords()
    val pairs = records.pairs
    var beforePromotion: (suspend () -> Unit)?
        get() = records.beforePromotion
        set(value) { records.beforePromotion = value }
    var afterPromotion: (() -> Unit)?
        get() = records.afterPromotion
        set(value) { records.afterPromotion = value }
    var beforeSave: (() -> Unit)?
        get() = records.beforeSave
        set(value) { records.beforeSave = value }
    var afterSave: (() -> Unit)?
        get() = records.afterSave
        set(value) { records.afterSave = value }
    val pushes = mutableListOf<ChangesDto>()
    var visibleAtFirstPull: List<String>? = null
    var createRequests = 0
    var createError = false
    var pullError = false
    var leaveError = false
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val server = PairSyncHttpServer { method, path, body ->
        if (path == "/v1/pairs/leave") {
            (if (leaveError) 500 else 200) to "{}"
        } else if (path.startsWith("/v1/pairs")) {
            if (!path.endsWith("/join")) createRequests++
            (if (createError) 500 else 200) to json.encodeToString(
                PairCredentialsDto.serializer(),
                PairCredentialsDto(pairId = SERVER_PAIR, deviceToken = "test-token", inviteCode = "ABCD")
            )
        } else {
            val response = runBlocking {
                if (method == "GET") {
                    if (visibleAtFirstPull == null) visibleAtFirstPull = visibleIds()
                    ChangesDto(
                        pair = PairDto(id = SERVER_PAIR, nameA = "Анна", nameB = "Виктор",
                            sinceMillis = 100, birthdayA = 200, birthdayB = 300, updatedAt = 50),
                        serverTime = 1
                    )
                } else {
                    pushes += json.decodeFromString(PushRequestDto.serializer(), body).changes
                    ChangesDto(serverTime = 2)
                }
            }
            (if (pullError) 500 else 200) to json.encodeToString(ChangesDto.serializer(), response)
        }
    }
    private val api = SyncApi(settings)
    private val status = SyncStatusHolder()
    private val pokes = emptyRepository<PokeRepository>()
    private val quizzes = emptyRepository<QuizScoreRepository>()
    private val lessons = emptyRepository<LessonRepository>()
    val cycle = records.cycle
    private val diary = emptyRepository<DiaryRepository>()
    private val reminders = emptyRepository<DiaryReminderRepository>()
    private val pending = PendingChanges(settings, pairs, records.calendar, records.wishes,
        records.gifts, pokes, quizzes, lessons, records.tasks, cycle, diary, reminders, status, scope)
    val engine = SyncEngine(settings, api, pairs, records.calendar, records.wishes, records.gifts,
        pokes, quizzes, lessons, records.tasks, cycle, diary, reminders, status)
    val controller = SyncController(settings, api, engine, object : SyncScheduling {
        override fun schedulePeriodic() = Unit
        override fun cancelPeriodic() = Unit
        override fun syncNow() = Unit
    }, status, pending)

    suspend fun seedLocalRecords() {
        settings.setServerUrl("http://127.0.0.1:${server.port}")
        settings.deviceId()
        pairs.save(Pair(id = LOCAL_PAIR, nameA = "А", nameB = "Б", sinceMillis = 10, updatedAt = 10))
        records.calendar.upsert(CalendarEvent("event", LOCAL_PAIR, "Прогулка", 100, updatedAt = 10))
        records.wishes.upsert(Wish("wish", LOCAL_PAIR, "Книга", updatedAt = 11))
        records.gifts.upsert(Gift("gift", LOCAL_PAIR, "Подарок", wishId = "wish", updatedAt = 12))
        records.tasks.save(SharedTask("task", LOCAL_PAIR, "Купить билеты", createdAt = 10,
            updatedAt = 13, version = 7))
    }

    suspend fun seedCycleRecords() {
        cycle.saveDay(CycleDay("cycle-active", LOCAL_PAIR, 1_700_006_400_000L,
            period = true, flow = PeriodFlow.HEAVY, symptoms = listOf("cramps"),
            mood = "anxious", weight = 61.4f, note = "Нужен отдых", updatedAt = 14))
        cycle.saveDay(CycleDay("cycle-deleted", LOCAL_PAIR, 1_700_092_800_000L,
            period = true, flow = PeriodFlow.MEDIUM, symptoms = listOf("headache"),
            mood = "sad", weight = 62f, note = "Удалённая медицинская запись", updatedAt = 16, deletedAt = 15))
        cycle.saveSettings(CycleSettings("cycle-settings", LOCAL_PAIR, 30, 6, updatedAt = 17))
    }

    suspend fun visibleIds(): List<String> = records.calendar.observeEvents().first().map { it.id } +
        records.wishes.observeWishes().first().map { it.id } +
        records.gifts.observeGifts().first().map { it.id } + records.tasks.observe().first().map { it.id }

    suspend fun recordPairIds(): List<String> =
        records.calendar.observeEventsIncludingDeleted().first().map { it.pairId } +
            records.wishes.observeWishesIncludingDeleted().first().map { it.pairId } +
            records.gifts.observeGiftsIncludingDeleted().first().map { it.pairId } +
            records.tasks.observeIncludingDeleted().first().map { it.pairId }

    override fun close() {
        scope.cancel()
        server.close()
    }
}

private class MemorySyncPreferences : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    private val mutex = Mutex()
    var writeError: IOException? = null
    override val data: Flow<Preferences> = state
    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = mutex.withLock {
        writeError?.let { throw it }
        transform(state.value).also { state.value = it }
    }
}

private class MemoryPairRecords {
    var beforePromotion: (suspend () -> Unit)? = null
    var afterPromotion: (() -> Unit)? = null
    var beforeSave: (() -> Unit)? = null
    var afterSave: (() -> Unit)? = null
    private val profile = MutableStateFlow<Pair?>(null)
    private val eventRows = mutableListOf<CalendarEvent>()
    private val wishRows = mutableListOf<Wish>()
    private val giftRows = mutableListOf<Gift>()
    private val taskRows = mutableListOf<SharedTask>()
    private val cycleDays = mutableListOf<CycleDay>()
    private val cycleSettings = mutableListOf<CycleSettings>()
    val pairs = object : PairRepository {
        override fun observe(): Flow<Pair?> = profile
        override suspend fun current(): Pair? = profile.value
        override suspend fun save(pair: Pair) {
            beforeSave?.invoke()
            profile.value = pair
            afterSave?.invoke()
        }
        override suspend fun promoteLocalPair(sourceId: String, replacement: Pair) {
            beforePromotion?.invoke()
            check(profile.value?.id == sourceId)
            eventRows.replaceAll { if (it.pairId == sourceId) it.copy(pairId = replacement.id) else it }
            wishRows.replaceAll { if (it.pairId == sourceId) it.copy(pairId = replacement.id) else it }
            giftRows.replaceAll { if (it.pairId == sourceId) it.copy(pairId = replacement.id) else it }
            taskRows.replaceAll { if (it.pairId == sourceId) it.copy(pairId = replacement.id) else it }
            cycleDays.replaceAll { if (it.pairId == sourceId) it.copy(pairId = replacement.id) else it }
            cycleSettings.replaceAll { if (it.pairId == sourceId) it.copy(pairId = replacement.id) else it }
            profile.value = replacement
            afterPromotion?.invoke()
        }
    }
    val cycle = object : CycleRepository {
        override fun observeDays() = profile.map { pair -> cycleDays.filter { it.pairId == pair?.id && it.deletedAt == null } }
        override fun observeDaysIncludingDeleted() = flowOf(cycleDays.toList())
        override fun observeSettings() = profile.map { pair -> cycleSettings.firstOrNull { it.pairId == pair?.id && it.deletedAt == null } }
        override fun observeSettingsIncludingDeleted() = flowOf(cycleSettings.toList())
        override suspend fun saveDay(day: CycleDay) {
            cycleDays.removeAll { it.id == day.id }; cycleDays += day
        }
        override suspend fun saveSettings(settings: CycleSettings) {
            cycleSettings.removeAll { it.id == settings.id }; cycleSettings += settings
        }
    }
    val calendar = object : CalendarRepository {
        override fun observeEvents() = profile.map { pair -> eventRows.filter { it.pairId == pair?.id && it.deletedAt == null } }
        override fun observeEventsIncludingDeleted() = flowOf(eventRows.toList())
        override suspend fun upsert(event: CalendarEvent) {
            eventRows.removeAll { it.id == event.id }; eventRows += event
        }
        override suspend fun delete(id: String) = error("unused")
    }
    val wishes = object : WishRepository {
        override fun observeWishes() = profile.map { pair -> wishRows.filter { it.pairId == pair?.id && it.deletedAt == null } }
        override fun observeWishesIncludingDeleted() = flowOf(wishRows.toList())
        override suspend fun upsert(wish: Wish) {
            wishRows.removeAll { it.id == wish.id }; wishRows += wish
        }
        override suspend fun delete(id: String) = error("unused")
    }
    val gifts = object : GiftRepository {
        override fun observeGifts() = profile.map { pair -> giftRows.filter { it.pairId == pair?.id && it.deletedAt == null } }
        override fun observeGiftsIncludingDeleted() = flowOf(giftRows.toList())
        override suspend fun upsert(gift: Gift) {
            giftRows.removeAll { it.id == gift.id }; giftRows += gift
        }
        override suspend fun delete(id: String) = error("unused")
    }
    val tasks = object : TaskRepository {
        override fun observe() = profile.map { pair -> taskRows.filter { it.pairId == pair?.id && it.deletedAt == null } }
        override fun observeIncludingDeleted() = flowOf(taskRows.toList())
        override suspend fun save(task: SharedTask) {
            taskRows.removeAll { it.id == task.id }; taskRows += task
        }
        override suspend fun delete(task: SharedTask) = error("unused")
    }
}

/** Незаполненные таблицы: чтение пустое, неожиданные записи сразу проваливают тест. */
private inline fun <reified T : Any> emptyRepository(): T = requireNotNull(T::class.java.cast(
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        if (method.returnType == Flow::class.java) flowOf(emptyList<Nothing>())
        else error("Unexpected repository call: ${method.name}")
    }
))

/** Локальный HTTP-контракт без Android и дополнительных сетевых зависимостей. */
private class PairSyncHttpServer(
    private val respond: (method: String, path: String, body: String) -> kotlin.Pair<Int, String>
) : AutoCloseable {
    private val socket = ServerSocket().apply { bind(InetSocketAddress("127.0.0.1", 0)) }
    val port: Int = socket.localPort
    private val worker = thread(isDaemon = true, name = "pair-sync-test") {
        try {
            while (!socket.isClosed) {
                socket.accept().use { client ->
                    val input = client.getInputStream().buffered()
                    fun line(): String = buildString {
                        while (true) {
                            val byte = input.read()
                            if (byte < 0 || byte == 10) break
                            if (byte != 13) append(byte.toChar())
                        }
                    }
                    val request = line().split(' ')
                    var length = 0
                    while (true) {
                        val header = line()
                        if (header.isEmpty()) break
                        if (header.startsWith("Content-Length:", ignoreCase = true)) {
                            length = header.substringAfter(':').trim().toInt()
                        }
                    }
                    val bytes = ByteArray(length)
                    var read = 0
                    while (read < length) {
                        val count = input.read(bytes, read, length - read)
                        check(count > 0)
                        read += count
                    }
                    val (status, response) = respond(request[0], request[1], bytes.toString(Charsets.UTF_8))
                    val body = response.toByteArray(Charsets.UTF_8)
                    client.getOutputStream().use { output ->
                        output.write(("HTTP/1.1 $status Test\r\nContent-Type: application/json\r\n" +
                            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray())
                        output.write(body)
                    }
                }
            }
        } catch (closed: SocketException) {
            if (!socket.isClosed) throw closed
        }
    }
    override fun close() {
        socket.close()
        worker.join(1_000)
    }
}
