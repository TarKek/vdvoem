package app.vdvoem.core.data.repository

import app.vdvoem.core.data.LocalChangeSignal
import app.vdvoem.core.data.db.PairEntryEntity
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.db.withTransaction
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private val collaborative = setOf("date", "plan", "topic", "packing")
private val immutable = setOf("round", "answer", "quizStart", "quizSheet", "bingo", "bingoCell")
private val paired = setOf("need", "needAck", "drawing", "bingo", "bingoCell")
private val parents = mapOf("answer" to "round", "topic" to "plan", "homeworkStatus" to "homework",
    "needAck" to "need", "packed" to "packing", "bingoCell" to "bingo",
    "quizDraft" to "quizStart", "quizSheet" to "quizStart")
private val localOnly = setOf("favorite", "quizDraft", "drawingDraft", "drawingHidden")
private val kindsAllowed = collaborative + immutable + localOnly + parents.keys + paired + setOf("mood", "support", "homework")

private fun PairEntryEntity.visible(access: PreferenceAccess) = deletedAt == null &&
    if (attached) access.connected && pairId == access.pairId && (shared || ownerDeviceId == access.ownerDeviceId)
    else ownerDeviceId == access.ownerDeviceId

internal fun PairEntryEntity.publication(): PublishedEntry? {
    if (!attached || !pending || kind in localOnly) return null
    val revoked = deletedAt ?: updatedAt.takeUnless { shared }
    return PublishedEntry(id, kind, if (revoked == null) payload else "", ownerDeviceId, pairId,
        updatedAt, version, parentId, revoked)
}

/** Публикация и локальный текст меняются в одной транзакции, включая отзыв без сети. */
class RoomPairEntryRepository(
    private val db: VdvoemDatabase, private val session: PreferenceSession
) : PairEntryRepository, PairEntryExchange {
    private val dao = db.pairEntryDao()

    override fun observe(vararg kinds: String): Flow<PairFeed> = combine(
        session.state, dao.observe(kinds.toList())
    ) { _, rows ->
        val access = session.current()
        PairFeed(access, rows.filter { it.visible(access) }.map {
            PairEntry(it.id, it.kind, it.payload, it.ownerDeviceId, it.pairId, it.shared, it.updatedAt, it.version, it.parentId)
        })
    }.distinctUntilChanged()

    override suspend fun save(kind: String, id: String, payload: String, shared: Boolean,
        access: PreferenceAccess, parentId: String): Boolean {
        if (kind !in kindsAllowed || !uuid.matches(id) || access.ownerDeviceId.isBlank() ||
            payload.encodeToByteArray().size > (if (kind == "homework") 1_500_000 else 128_000) ||
            runCatching { Json.parseToJsonElement(payload) }.getOrNull() !is JsonObject ||
            (kind in localOnly && shared) || (kind in immutable && !shared) ||
            (kind in paired && (!access.connected || !shared)) ||
            (kind in setOf("packing", "packed") && !shared) ||
            (kind.startsWith("quiz") && !access.connected)) return false
        return write(access, notify = kind !in localOnly) {
            val old = dao.find(id)
            if (kind == "quizStart" && dao.hasQuiz(access.pairId, access.ownerDeviceId, payload)) return@write false
            // Удаление одного ответа из старой личной памятки оставляет остальные локальными.
            if (!shared && (kind == "mood" || kind == "support" && old?.shared != false)) return@write false
            if (old != null && (!old.visible(access) || old.kind != kind || old.parentId != parentId ||
                kind in immutable || (old.ownerDeviceId != access.ownerDeviceId && (kind !in collaborative || !shared)))) return@write false
            if (kind in parents) {
                val parent = dao.find(parentId) ?: return@write false
                if (!parent.visible(access) || parent.kind != parents[kind] || shared && !parent.shared) return@write false
                if (kind == "needAck" && parent.ownerDeviceId == access.ownerDeviceId) return@write false
                if (kind == "answer" && dao.children(parentId).any { it.ownerDeviceId == access.ownerDeviceId }) return@write false
                if (parent.kind == "quizStart") {
                    if (parent.ownerDeviceId != access.ownerDeviceId || dao.children(parentId).any {
                        it.kind == "quizSheet" || kind == "quizDraft" && it.id != id
                    }) return@write false
                    if (kind == "quizSheet") dao.clearDraft(parentId)
                }
            } else if (parentId.isNotEmpty()) return@write false
            val attached = old?.attached == true || kind == "quizDraft" || ((shared || kind == "drawingHidden") && access.connected)
            val pair = if (attached) access.pairId else old?.pairId ?: dao.getOrCreateLocalPair().id
            val now = maxOf(currentTimeMillis(), (old?.updatedAt ?: 0) + 1)
            dao.put(PairEntryEntity(id, kind, payload, old?.ownerDeviceId ?: access.ownerDeviceId, pair,
                parentId, shared, now, (old?.version ?: 0) + 1, null,
                shared || (attached && (old?.shared == true || old?.pending == true)), attached))
            if (!shared && old?.shared == true) hideChildren(id, now)
            true
        }
    }

    override suspend fun remove(id: String, access: PreferenceAccess) = write(access) {
        val row = dao.find(id) ?: return@write false
        if (!row.visible(access) || row.kind in immutable ||
            row.ownerDeviceId != access.ownerDeviceId && row.kind !in collaborative) return@write false
        val now = maxOf(currentTimeMillis(), row.updatedAt + 1)
        dao.put(row.copy(payload = "", deletedAt = now, updatedAt = now, version = row.version + 1,
            pending = row.attached && (row.shared || row.pending)))
        hideChildren(id, now)
        true
    }

    private suspend fun hideChildren(id: String, now: Long) {
        dao.children(id).forEach { dao.put(it.copy(payload = "", deletedAt = now, pending = false)) }
    }

    private suspend fun write(access: PreferenceAccess, notify: Boolean = true, block: suspend () -> Boolean): Boolean {
        val saved = db.withTransaction { session.current() == access && block() }
        if (saved && notify) LocalChangeSignal.notifyLocalWrite()
        return saved
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun pendingCount() = session.state.flatMapLatest { dao.count(it.pairId, it.ownerDeviceId) }

    override suspend fun pending(access: PreferenceAccess) = db.withTransaction {
        check(access.connected && session.current() == access)
        dao.attach(access.pairId, access.ownerDeviceId)
        dao.pending(access.pairId).mapNotNull { it.publication() }
    }

    override suspend fun merge(entries: List<PublishedEntry>, access: PreferenceAccess) = db.withTransaction {
        check(access.connected && session.current() == access)
        var applied = 0
        val starts = mutableListOf<PublishedEntry>()
        val needs = mutableListOf<PublishedEntry>()
        for (remote in entries.sortedBy { it.parentId.isNotEmpty() }) {
            if (remote.pairId != access.pairId || remote.kind !in kindsAllowed || remote.kind in localOnly) continue
            val old = dao.find(remote.id)
            if (old != null) {
                if (!old.attached || old.pairId != remote.pairId || old.ownerDeviceId != remote.ownerDeviceId ||
                    old.kind != remote.kind || old.parentId != remote.parentId) continue
                if (!old.shared && old.ownerDeviceId == access.ownerDeviceId) {
                    // Подтверждение отзыва никогда не стирает приватный оригинал.
                    if (remote.deletedAt != null && remote.version >= old.version) dao.put(old.copy(pending = false))
                    continue
                }
                // Удалённый общий план/тему нельзя воскресить отложенной правкой. Для личных
                // записей tombstone может быть отзывом перед повторной публикацией автора.
                val finalDeletion = remote.deletedAt != null &&
                    (remote.ownerDeviceId != access.ownerDeviceId || remote.kind in collaborative || remote.kind in immutable)
                if (!finalDeletion && (old.version > remote.version ||
                    old.version == remote.version && old.updatedAt > remote.updatedAt)) continue
            }
            if (remote.parentId.isNotEmpty() && remote.deletedAt == null) {
                val parent = dao.find(remote.parentId) ?: continue
                if (!parent.visible(access) || !parent.shared) continue
                if (remote.kind == "quizSheet") {
                    if (parent.kind != "quizStart" || parent.ownerDeviceId != remote.ownerDeviceId) continue
                    dao.clearDraft(parent.id)
                }
            }
            if (old == null && remote.kind == "quizStart" && remote.deletedAt == null &&
                remote.ownerDeviceId != access.ownerDeviceId) starts += remote
            if (remote.kind == "need" && remote.ownerDeviceId != access.ownerDeviceId &&
                (old == null || old.version != remote.version || old.updatedAt != remote.updatedAt)) needs += remote
            dao.put(PairEntryEntity(remote.id, remote.kind, if (remote.deletedAt == null) remote.payload else "",
                remote.ownerDeviceId, remote.pairId, remote.parentId, true, remote.updatedAt, remote.version,
                remote.deletedAt, pending = false, attached = true))
            if (remote.deletedAt != null) hideChildren(remote.id, remote.updatedAt)
            applied++
        }
        EntryMerge(applied, starts.filterNot { dao.hasQuiz(access.pairId, access.ownerDeviceId, it.payload) }, needs)
    }

    override suspend fun detach() = db.withTransaction {
        val personal = dao.personal(session.current().ownerDeviceId)
        dao.clearAttached()
        // Даже при повторном вступлении не публикуем заново личные записи без согласия.
        personal.forEach { dao.put(it.copy(id = randomUuid(), shared = false, pending = false, attached = false)) }
    }

    private companion object {
        val uuid = Regex("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")
    }
}
