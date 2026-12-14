package app.vdvoem.ui.sync

import androidx.lifecycle.ViewModel
import app.vdvoem.core.data.LocalChangeSignal
import app.vdvoem.core.data.db.PairEntryEntity
import app.vdvoem.core.data.repository.RoomBackupEntries
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.repository.PreferenceSession
import app.vdvoem.core.data.db.withTransaction
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.repository.RoomDiaryRepository
import app.vdvoem.core.data.repository.RoomDiaryReminderRepository
import app.vdvoem.core.domain.device.DeviceIdentity
import app.vdvoem.core.domain.model.GiftStatus
import app.vdvoem.core.domain.model.DiaryReminder
import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.repository.CycleRepository
import app.vdvoem.core.domain.repository.GiftRepository
import app.vdvoem.core.domain.repository.LessonRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.repository.PokeRepository
import app.vdvoem.core.domain.repository.QuizScoreRepository
import app.vdvoem.core.domain.repository.TaskRepository
import app.vdvoem.core.domain.repository.WishRepository
import app.vdvoem.sync.PairBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class ImportResult(
    val ok: Boolean,
    val imported: Int = 0,
    val skipped: Int = 0
)

/** Атомарный LWW-импорт и приватный экспорт ручной копии пары. */
class BackupViewModel(
    private val pairRepository: PairRepository,
    private val calendarRepository: CalendarRepository,
    private val wishRepository: WishRepository,
    private val giftRepository: GiftRepository,
    private val pokeRepository: PokeRepository,
    private val quizScoreRepository: QuizScoreRepository,
    private val lessonRepository: LessonRepository,
    private val taskRepository: TaskRepository,
    private val cycleRepository: CycleRepository,
    private val deviceIdentity: DeviceIdentity,
    private val database: VdvoemDatabase
) : ViewModel() {

    // Дневник пишется через репозиторий: так же, как остальные сущности резервной копии,
    // он поднимает LocalChangeSignal и попадёт в синхронизацию.
    private val diaryRepository = RoomDiaryRepository(database.diaryDao())

    // Напоминания — тоже через репозиторий: общие попадут в синхронизацию, личные
    // останутся на устройстве, но сохранятся в ручной копии.
    private val diaryReminderRepository = RoomDiaryReminderRepository(database.diaryReminderDao())

    suspend fun buildExport(session: PreferenceSession): String? = withContext(Dispatchers.IO) {
        val snapshot = database.withTransaction {
            val access = session.current()
            val myDevice = deviceIdentity.deviceId()
            val pair = pairRepository.current() ?: return@withTransaction null
            if (access.ownerDeviceId != myDevice || access.connected && access.pairId != pair.id) return@withTransaction null
            val rows = RoomBackupEntries(database).active(PairBackup.kinds)
            PairBackup.Snapshot(
                pair = pair,
                pairEntries = exportEntries(rows, pair.id, access),
                events = calendarRepository.observeEvents().first(),
                wishes = wishRepository.observeWishes().first().filter {
                    !it.surprise || it.ownerDeviceId == myDevice
                },
                gifts = giftRepository.observeGifts().first().filter {
                    !it.surprise || it.status == GiftStatus.GIVEN || it.ownerDeviceId == myDevice
                },
                pokes = pokeRepository.observe().first(),
                quizScores = quizScoreRepository.observe().first(),
                lessons = lessonRepository.observe().first(),
                tasks = taskRepository.observe().first(),
                // Ручная копия не содержит приватный payload удалённых медицинских записей.
                cycleDays = cycleRepository.observeDays().first(),
                diaryEntries = diaryRepository.observeEntries().first(),
                // Без tombstone: удалённые напоминания в копию не переносим,
                // выполненные — переносим.
                diaryReminders = exportReminders(diaryReminderRepository.observeRemindersIncludingDeleted().first(), pair.id),
                cycleSettings = cycleRepository.observeSettings().first()
            ).also { check(session.current() == access) }
        } ?: return@withContext null
        check(PairBackup.prepare(snapshot, snapshot.pair?.id, null) != null)
        PairBackup.export(snapshot)
    }

    suspend fun import(raw: String, session: PreferenceSession): ImportResult = withContext(Dispatchers.IO) {
        val source = PairBackup.parse(raw) ?: return@withContext ImportResult(ok = false)
        val myDevice = deviceIdentity.deviceId()
        val result = database.withTransaction {
            val access = session.current()
            check(access.ownerDeviceId == myDevice && myDevice.isNotBlank())
            // current() выполняет repair, поэтому до проверки файла читаем профиль без побочных эффектов.
            val localPair = database.pairDao().currentPair()
            val snapshot = PairBackup.prepare(source, localPair?.id, access.pairId.takeIf { access.connected })
                ?: return@withTransaction ImportResult(false)
            val target = snapshot.pair?.id ?: checkNotNull(localPair).id
            val writes = mutableListOf<suspend () -> Unit>()
            snapshot.pair?.let { incoming ->
                if (localPair == null || localPair.id != target || incoming.updatedAt > localPair.updatedAt) {
                    writes += { pairRepository.save(incoming) }
                }
            }
            fun belongs(id: String?) = id == null || id == target || id == "local" || id.isEmpty()

            val events = calendarRepository.observeEventsIncludingDeleted().first().associateBy { it.id }
            snapshot.events.forEach { incoming ->
                val local = events[incoming.id]
                if (isNewer(incoming.updatedAt, incoming.deletedAt, local?.updatedAt, local?.deletedAt)) {
                    writes += { calendarRepository.upsert(incoming) }
                }
            }

            val wishes = wishRepository.observeWishesIncludingDeleted().first().associateBy { it.id }
            snapshot.wishes.filter { !it.surprise || it.ownerDeviceId == myDevice }.forEach { incoming ->
                val local = wishes[incoming.id]
                if (isNewer(incoming.updatedAt, incoming.deletedAt, local?.updatedAt, local?.deletedAt)) {
                    if (local == null || !local.surprise || local.ownerDeviceId == myDevice) {
                        writes += { wishRepository.upsert(incoming) }
                    }
                }
            }

            val gifts = giftRepository.observeGiftsIncludingDeleted().first().associateBy { it.id }
            snapshot.gifts.filter {
                !it.surprise || it.status == GiftStatus.GIVEN || it.ownerDeviceId == myDevice
            }.forEach { incoming ->
                val local = gifts[incoming.id]
                if (isNewer(incoming.updatedAt, incoming.deletedAt, local?.updatedAt, local?.deletedAt)) {
                    if (local == null || !local.surprise || local.status == GiftStatus.GIVEN || local.ownerDeviceId == myDevice) {
                        writes += { giftRepository.upsert(incoming) }
                    }
                }
            }

            val pokes = pokeRepository.observeIncludingDeleted().first().associateBy { it.id }
            snapshot.pokes.forEach { incoming ->
                val local = pokes[incoming.id]
                if (isNewer(incoming.updatedAt, incoming.deletedAt, local?.updatedAt, local?.deletedAt)) {
                    writes += { pokeRepository.save(incoming) }
                }
            }

            val scores = quizScoreRepository.observeIncludingDeleted().first().associateBy { it.id }
            snapshot.quizScores.forEach { incoming ->
                val local = scores[incoming.id]
                if (isNewer(incoming.updatedAt, incoming.deletedAt, local?.updatedAt, local?.deletedAt)) {
                    writes += { quizScoreRepository.save(incoming) }
                }
            }

            val lessons = lessonRepository.observeIncludingDeleted().first().associateBy { it.id }
            snapshot.lessons.forEach { incoming ->
                val local = lessons[incoming.id]
                if (isNewer(incoming.updatedAt, incoming.deletedAt, local?.updatedAt, local?.deletedAt)) {
                    writes += { lessonRepository.save(incoming) }
                }
            }

            val tasks = taskRepository.observeIncludingDeleted().first().associateBy { it.id }
            snapshot.tasks.forEach { incoming ->
                val local = tasks[incoming.id]
                if (isNewer(incoming.updatedAt, incoming.deletedAt, local?.updatedAt, local?.deletedAt)) {
                    writes += { taskRepository.save(incoming) }
                }
            }

            val days = cycleRepository.observeDaysIncludingDeleted().first().associateBy { it.id }
            snapshot.cycleDays.forEach { incoming ->
                val local = days[incoming.id]
                if (isNewer(incoming.updatedAt, incoming.deletedAt, local?.updatedAt, local?.deletedAt)) {
                    writes += { cycleRepository.saveDay(incoming) }
                }
            }

            val diaryEntries = diaryRepository.observeEntriesIncludingDeleted().first()
                .associateBy { it.id }
            snapshot.diaryEntries.forEach { incoming ->
                val local = diaryEntries[incoming.id]
                if (isNewer(incoming.updatedAt, incoming.deletedAt, local?.updatedAt, local?.deletedAt)) {
                    writes += { diaryRepository.upsert(incoming) }
                }
            }

            val reminders = diaryReminderRepository.observeRemindersIncludingDeleted().first()
                .associateBy { it.id }
            snapshot.diaryReminders.forEach { incoming ->
                val local = reminders[incoming.id]
                if (isNewer(incoming.updatedAt, incoming.deletedAt, local?.updatedAt, local?.deletedAt)) {
                    if (local == null || local.isPrivate == incoming.isPrivate) {
                        writes += { diaryReminderRepository.upsert(incoming) }
                    }
                }
            }

            if (snapshot.events.any { !belongs(events[it.id]?.pairId) } ||
                snapshot.wishes.any { !belongs(wishes[it.id]?.pairId) } ||
                snapshot.gifts.any { !belongs(gifts[it.id]?.pairId) || !belongs(wishes[it.wishId]?.pairId) } ||
                snapshot.pokes.any { !belongs(pokes[it.id]?.pairId) } ||
                snapshot.quizScores.any { !belongs(scores[it.id]?.pairId) } ||
                snapshot.lessons.any { !belongs(lessons[it.id]?.pairId) } ||
                snapshot.tasks.any { !belongs(tasks[it.id]?.pairId) } ||
                snapshot.cycleDays.any { !belongs(days[it.id]?.pairId) } ||
                snapshot.diaryEntries.any { !belongs(diaryEntries[it.id]?.pairId) } ||
                snapshot.diaryReminders.any { !belongs(reminders[it.id]?.pairId) }) return@withTransaction ImportResult(false)

            snapshot.cycleSettings?.let { incoming ->
                val local = cycleRepository.observeSettingsIncludingDeleted().first()
                    .firstOrNull { it.id == incoming.id }
                if (!belongs(local?.pairId)) return@withTransaction ImportResult(false)
                if (isNewer(incoming.updatedAt, incoming.deletedAt, local?.updatedAt, local?.deletedAt)) {
                    writes += { cycleRepository.saveSettings(incoming) }
                }
            }
            val store = RoomBackupEntries(database)
            val existing = store.related(snapshot.pairEntries, target) ?: return@withTransaction ImportResult(false)
            val entries = restoreEntries(snapshot.pairEntries, existing, target, access)
            val count = writes.size + entries.size - if (source.pair == null && snapshot.pair != null) 1 else 0
            if (count == 0) return@withTransaction ImportResult(true, skipped = source.total)
            check(session.current() == access)
            LocalChangeSignal.muted {
                writes.forEach { it() }
                store.apply(entries, target, access)
            }
            check(session.current() == access)
            ImportResult(true, count, source.total - count)
        }
        if (result.imported > 0) LocalChangeSignal.notifyLocalWrite()
        result
    }
}

internal fun isNewer(remoteAt: Long, remoteDeleted: Long?, localAt: Long?, localDeleted: Long?): Boolean {
    val incoming = maxOf(remoteAt, remoteDeleted ?: Long.MIN_VALUE)
    val current = maxOf(localAt ?: Long.MIN_VALUE, localDeleted ?: Long.MIN_VALUE)
    return incoming > current || incoming == current && remoteDeleted != null && localDeleted == null
}

internal fun exportReminders(rows: List<DiaryReminder>, target: String) =
    rows.filter { it.deletedAt == null && it.pairId == target }

internal fun exportEntries(rows: List<PairEntryEntity>, target: String, access: PreferenceAccess): List<PairEntry> {
    if (access.connected && access.pairId != target) return emptyList()
    val connected = access.connected && access.pairId == target
    val visible = rows.filter { row ->
        row.kind in PairBackup.kinds && row.pairId == target && row.deletedAt == null && (!row.attached || connected) &&
            (row.ownerDeviceId == access.ownerDeviceId || row.attached && row.shared &&
                (row.kind in PairBackup.collaborative || row.kind == "round" || row.kind == "homework")) &&
            (!row.kind.startsWith("quiz") || connected && row.attached)
    }.map { PairEntry(it.id, it.kind, it.payload, it.ownerDeviceId, it.pairId, it.shared, it.updatedAt, it.version, it.parentId) }
        .filter(PairBackup::validEntry)
    val parents = visible.associateBy { it.id }
    return visible.filter { row ->
        row.parentId.isEmpty() || parents[row.parentId]?.let {
            it.kind == PairBackup.parents[row.kind] && it.shared &&
                (row.kind != "quizSheet" || it.ownerDeviceId == row.ownerDeviceId)
        } == true
    }
}

/** Привязка и очередь определяются текущей сессией, а не содержимым файла. */
internal fun restoreEntries(
    incoming: List<PairEntry>, existing: Map<String, PairEntryEntity>, target: String, access: PreferenceAccess
): List<PairEntryEntity> {
    if (access.connected && access.pairId != target) return emptyList()
    val connected = access.connected && access.pairId == target
    val rows = existing.toMutableMap()
    val result = mutableListOf<PairEntryEntity>()
    val attempts = rows.values.filter { it.kind == "quizStart" && it.pairId == target && it.deletedAt == null &&
        it.ownerDeviceId == access.ownerDeviceId }.mapTo(mutableSetOf()) {
        val start = PairEntry(it.id, it.kind, it.payload, it.ownerDeviceId, it.pairId, it.shared, it.updatedAt, it.version)
        if (PairBackup.validEntry(start)) PairBackup.quizKey(start) else it.payload
    }
    val replies = rows.values.filter { it.deletedAt == null && it.ownerDeviceId == access.ownerDeviceId }
        .mapTo(mutableSetOf()) { it.kind to it.parentId }
    val originals = incoming.associateBy { it.id }
    for (row in incoming.sortedBy { it.parentId.isNotEmpty() }) {
        val mine = row.ownerDeviceId == access.ownerDeviceId
        if (row.pairId != target || !PairBackup.validEntry(row)) continue
        if (!mine && (!connected || !row.shared || row.kind !in PairBackup.collaborative && row.kind != "round")) continue
        if (!connected && (row.kind in PairBackup.immutable || row.kind == "homeworkStatus")) continue
        val old = rows[row.id]
        // Только синхронизация исходной пары может вернуть отложенную при выходе запись.
        if (old?.kind?.startsWith("parked:") == true) continue
        if (old != null && (old.deletedAt != null || old.pairId != target || old.kind != row.kind ||
                old.ownerDeviceId != row.ownerDeviceId || old.parentId != row.parentId || old.shared != row.shared ||
                old.attached && !connected || old.pending || !mine || row.kind in PairBackup.immutable ||
                old.version > row.version || old.version == row.version && old.updatedAt >= row.updatedAt)) continue
        if (row.parentId.isNotEmpty()) {
            val parent = rows[row.parentId] ?: continue
            val original = originals[row.parentId]
            if (original != null && (parent.kind != original.kind || parent.ownerDeviceId != original.ownerDeviceId ||
                parent.kind in PairBackup.immutable && parent.payload !=
                    (if (original.kind == "quizStart") PairBackup.quizKey(original) else original.payload))) continue
            if (parent.pairId != target || parent.deletedAt != null || !parent.shared ||
                parent.kind != PairBackup.parents[row.kind] || parent.attached && !connected ||
                !parent.attached && parent.ownerDeviceId != access.ownerDeviceId ||
                connected && !parent.attached || row.kind == "homeworkStatus" && parent.ownerDeviceId == access.ownerDeviceId ||
                row.kind == "quizSheet" && parent.ownerDeviceId != row.ownerDeviceId) continue
            if (old == null && row.kind != "topic" && !replies.add(row.kind to row.parentId)) continue
        }
        val payload = if (row.kind == "quizStart") PairBackup.quizKey(row) else row.payload
        if (row.kind == "quizStart" && !attempts.add(payload)) continue
        val shared = row.shared && (connected || row.kind in PairBackup.collaborative)
        val entity = PairEntryEntity(row.id, row.kind, payload, row.ownerDeviceId, target, row.parentId,
            shared, row.updatedAt, row.version, null, pending = mine && shared && connected,
            attached = connected && (shared || old?.attached == true))
        rows[row.id] = entity
        result += entity
    }
    return result
}
