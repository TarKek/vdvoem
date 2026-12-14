package app.vdvoem.ci

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.db.createDatabase
import app.vdvoem.core.data.repository.*
import app.vdvoem.core.domain.device.DeviceIdentity
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishStatus
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.repository.PreferenceSession
import app.vdvoem.sync.PairBackup
import app.vdvoem.ui.sync.BackupViewModel
import app.vdvoem.ui.sync.ImportResult
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class BackupPersistenceTest {
    private fun id() = UUID.randomUUID().toString()
    private val pair = Pair(id(), "А", "Б", 0L, updatedAt = 10L)
    private val owner = id()
    private val session = object : PreferenceSession {
        override val state = MutableStateFlow(PreferenceAccess(owner, pair.id, true))
        override suspend fun current() = state.value
    }

    private fun withDatabase(test: suspend (VdvoemDatabase) -> Unit) = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, id()).apply { check(mkdirs()) }
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String) = File(root, File(name).name)
        }
        val db = createDatabase(context)
        try {
            withTimeout(20_000) { test(db) }
        } finally {
            db.close()
            root.deleteRecursively()
        }
    }

    private fun backup(db: VdvoemDatabase) = BackupViewModel(
        RoomPairRepository(db.pairDao()), RoomCalendarRepository(db.eventDao()),
        RoomWishRepository(db.wishDao()), RoomGiftRepository(db.giftDao()),
        RoomPokeRepository(db.pokeDao()), RoomQuizScoreRepository(db.quizScoreDao()),
        RoomLessonRepository(db.lessonDao()), RoomTaskRepository(db.taskDao()),
        RoomCycleRepository(db.cycleDayDao(), db.cycleSettingsDao(), db.cyclePeriodDao(), db.cycleForecastSettingsDao()),
        object : DeviceIdentity { override suspend fun deviceId() = owner }, db
    )

    @Test fun restoresOnceAndRejectsAnotherPairWithoutChangingTheProfile() = withDatabase { db ->
        val vm = backup(db)
        val event = CalendarEvent(id(), pair.id, "Встреча", 1_700_006_400_000L, updatedAt = 11L)
        val plan = PairEntry(id(), "plan", "{}", owner, pair.id, true, 12, 1)
        val topic = PairEntry(id(), "topic", "{}", owner, pair.id, true, 13, 1, plan.id)
        val source = PairBackup.Snapshot(pair, listOf(event), emptyList(), emptyList(), pairEntries = listOf(topic, plan))
        val raw = PairBackup.export(source)
        assertEquals(ImportResult(true, 4), vm.import(raw, session))
        assertEquals(ImportResult(true, 0, 4), vm.import(raw, session))
        val exported = checkNotNull(PairBackup.parse(checkNotNull(vm.buildExport(session))))
        assertEquals(listOf(event), exported.events)
        assertEquals(setOf(plan, topic), exported.pairEntries.toSet())
        session.state.value = PreferenceAccess(owner)
        val foreign = pair.copy(id = id(), updatedAt = 50)
        val other = source.copy(pair = foreign, events = listOf(event.copy(id = id(), pairId = foreign.id)),
            pairEntries = emptyList())
        assertFalse(vm.import(PairBackup.export(other), session).ok)
        assertEquals(pair, RoomPairRepository(db.pairDao()).current())
        assertEquals(listOf(event), RoomCalendarRepository(db.eventDao()).observeEventsIncludingDeleted().first())
    }

    @Test fun convertDeleteAndReconvertKeepOneGiftAndDoNotResurrectAnOldBackup() = withDatabase { db ->
        val vm = backup(db)
        val wish = Wish(id(), pair.id, "Книга", updatedAt = 9_000_000_000_000L)
        val source = PairBackup.Snapshot(pair, emptyList(), listOf(wish), emptyList())
        assertEquals(ImportResult(true, 2), vm.import(PairBackup.export(source), session))
        val converter = RoomWishGiftConverter(db)
        val wishes = RoomWishRepository(db.wishDao())
        val gifts = RoomGiftRepository(db.giftDao())
        repeat(2) { converter.convert(wish.id) }
        val gift = gifts.observeGifts().first().single()
        assertEquals(WishStatus.RESERVED, wishes.observeWishes().first().single().status)
        val previous = checkNotNull(vm.buildExport(session))
        gifts.delete(gift.id)
        assertEquals(0, vm.import(previous, session).imported)
        assertEquals(WishStatus.WANTED, wishes.observeWishes().first().single().status)
        assertTrue(gifts.observeGifts().first().isEmpty())
        converter.convert(wish.id)
        val restored = gifts.observeGiftsIncludingDeleted().first().single()
        assertEquals(gift.id, restored.id)
        assertNull(restored.deletedAt)
        assertTrue(restored.updatedAt > gift.updatedAt)
    }
}
