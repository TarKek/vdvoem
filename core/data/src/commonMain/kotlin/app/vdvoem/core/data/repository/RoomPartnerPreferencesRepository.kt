package app.vdvoem.core.data.repository

import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

import app.vdvoem.core.data.LocalChangeSignal
import app.vdvoem.core.data.db.PartnerPreferencesDao
import app.vdvoem.core.data.db.PartnerPreferencesEntity
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.db.withTransaction
import app.vdvoem.core.domain.model.MAX_PREFERENCE_FIELD_LENGTH
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PartnerPreferencesRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.repository.PreferenceCards
import app.vdvoem.core.domain.repository.PreferenceSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class RoomPartnerPreferencesRepository internal constructor(
    private val dao: PartnerPreferencesDao,
    private val session: PreferenceSession,
    private val transaction: suspend (suspend () -> Unit) -> Unit
) : PartnerPreferencesRepository {
    constructor(database: VdvoemDatabase, session: PreferenceSession) : this(
        database.partnerPreferencesDao(),
        session,
        { block -> database.withTransaction(block) }
    )

    private val writeMutex = Mutex()

    override fun observe(): Flow<PreferenceCards> = combine(
        session.state,
        dao.observePreferencesIncludingDeleted()
    ) { _, rows ->
        // current() закрывает также окно, когда credentials уже сменились, а state ещё в доставке.
        val access = session.current()
        val visible = rows.accessibleTo(access)
        PreferenceCards(
            own = visible.ownFor(access)?.takeIf { it.deletedAt == null }?.toDomain(),
            partner = access.activePairId()?.let { pairId ->
                visible.firstOrNull {
                    it.pairId == pairId && it.ownerDeviceId != access.ownerDeviceId && it.deletedAt == null
                }?.toDomain()
            },
            access = access
        )
    }.distinctUntilChanged()

    override fun observeAllIncludingDeleted(): Flow<List<PartnerPreferences>> = combine(
        session.state,
        dao.observePreferencesIncludingDeleted()
    ) { _, rows ->
        rows.accessibleTo(session.current()).map { it.toDomain() }
    }.distinctUntilChanged()

    override suspend fun saveOwn(
        fields: PreferenceFields,
        expectedOwnerDeviceId: String
    ): PartnerPreferences = writeMutex.withLock {
        val access = session.current().requireOwner()
        check(expectedOwnerDeviceId == access.ownerDeviceId) { "Preference owner changed; reopen the editor" }
        require(fields.hasValidLengths()) { "Preference fields cannot exceed $MAX_PREFERENCE_FIELD_LENGTH characters" }
        val saved = withAccess(access) {
            val own = dao.allPreferencesIncludingDeleted().accessibleTo(access).ownFor(access)
            val pairId = access.activePairId() ?: own?.pairId ?: dao.getOrCreateLocalPair().id
            require(pairId.isUuid()) { "A UUID pair ID is required" }
            val samePair = own?.pairId == pairId
            val card = PartnerPreferences(
                id = own?.id?.takeIf { samePair } ?: randomUuid(),
                pairId = pairId,
                ownerDeviceId = access.ownerDeviceId,
                fields = fields,
                updatedAt = nextTimestamp(own?.updatedAt),
                version = own?.let { nextVersion(it.version) } ?: 1
            )
            dao.deleteOwnPreferencesExcept(access.ownerDeviceId, card.id)
            dao.upsertPreference(card.toEntity())
            card
        }
        LocalChangeSignal.notifyLocalWrite()
        saved
    }

    override suspend fun attachOwn(pairId: String) = writeMutex.withLock {
        val access = session.current().requireOwner()
        check(access.activePairId() == pairId) { "Only the active server pair can receive preferences" }
        val moved = withAccess(access) {
            val own = dao.allPreferencesIncludingDeleted().accessibleTo(access).ownFor(access)
            dao.deleteForeignPreferencesOutsidePair(access.ownerDeviceId, pairId)
            if (own == null) return@withAccess false
            val row = if (own.pairId == pairId) own else own.copy(
                id = randomUuid(),
                pairId = pairId,
                updatedAt = nextTimestamp(own.updatedAt),
                version = nextVersion(own.version)
            )
            dao.deleteOwnPreferencesExcept(access.ownerDeviceId, row.id)
            if (row != own) dao.upsertPreference(row)
            row != own
        }
        if (moved) LocalChangeSignal.notifyLocalWrite()
    }

    override suspend fun detachPartner() = writeMutex.withLock {
        val access = session.current().requireOwner()
        check(!access.connected) { "Clear server credentials before detaching preferences" }
        withAccess(access) {
            val own = dao.allPreferencesIncludingDeleted().accessibleTo(access).ownFor(access)
            dao.deleteForeignPreferences(access.ownerDeviceId)
            if (own != null) {
                // Отдельный локальный черновик: UUID серверной пары и её PK больше не используются.
                // Общий профиль/история остальных фич при выходе из пары не меняются.
                val draft = own.copy(
                    id = randomUuid(),
                    pairId = randomUuid(),
                    updatedAt = nextTimestamp(own.updatedAt),
                    version = nextVersion(own.version)
                )
                dao.deleteOwnPreferencesExcept(access.ownerDeviceId, draft.id)
                dao.upsertPreference(draft)
            }
        }
    }

    override suspend fun mergeRemote(items: List<PartnerPreferences>, access: PreferenceAccess) =
        writeMutex.withLock {
            val pairId = access.activePairId() ?: return@withLock
            if (!access.ownerDeviceId.isUuid() || session.current() != access) return@withLock
            withAccess(access) {
                for (item in items) {
                    if (!item.isValidFor(pairId)) continue
                    val byId = dao.preferenceById(item.id)
                    // Глобальный PK не даёт входящему UUID захватить чужую пару/автора.
                    if (byId != null && (byId.pairId != pairId || byId.ownerDeviceId != item.ownerDeviceId)) continue
                    val local = dao.preferenceForOwner(pairId, item.ownerDeviceId)
                    val incoming = item.toEntity()
                    if (local != null && !incoming.isNewerThan(local) && !incoming.isCanonicalCopyOf(local)) continue
                    if (local != null && local.id != incoming.id) dao.deletePreference(local.id)
                    dao.upsertPreference(incoming)
                }
            }
        }

    /** Повторная проверка после ожидания Room writer и перед commit; ошибка откатывает всё. */
    private suspend fun <T> withAccess(access: PreferenceAccess, block: suspend () -> T): T {
        var result: Result<T>? = null
        transaction {
            check(session.current() == access) { "Preference session changed" }
            result = Result.success(block())
            check(session.current() == access) { "Preference session changed" }
        }
        return checkNotNull(result).getOrThrow()
    }
}

private fun PreferenceAccess.requireOwner(): PreferenceAccess {
    require(ownerDeviceId.isUuid()) { "A UUID owner device ID is required" }
    require(!connected || pairId.isUuid()) { "A UUID server pair ID is required" }
    return this
}

private fun PreferenceAccess.activePairId(): String? = pairId.takeIf { connected && it.isUuid() }

private fun List<PartnerPreferencesEntity>.accessibleTo(access: PreferenceAccess): List<PartnerPreferencesEntity> {
    if (!access.ownerDeviceId.isUuid()) return emptyList()
    val activePair = access.activePairId()
    return filter {
        it.id.isUuid() && it.pairId.isUuid() && it.ownerDeviceId.isUuid() &&
            (it.ownerDeviceId == access.ownerDeviceId || it.pairId == activePair)
    }
}

private fun List<PartnerPreferencesEntity>.ownFor(access: PreferenceAccess): PartnerPreferencesEntity? {
    val own = filter { it.ownerDeviceId == access.ownerDeviceId }
    return own.firstOrNull { it.pairId == access.activePairId() }
        ?: own.maxWithOrNull(compareBy<PartnerPreferencesEntity> { it.updatedAt }.thenBy { it.version }.thenBy { it.id })
}

private fun PartnerPreferences.isValidFor(pairId: String): Boolean =
    this.pairId == pairId && id.isUuid() && ownerDeviceId.isUuid() && version > 0 && updatedAt >= 0 &&
        deletedAt?.let { it >= 0 && it <= updatedAt } != false && fields.hasValidLengths()

/** Версия приоритетна; timestamp разрешает конфликт одинаковых версий. */
private fun PartnerPreferencesEntity.isNewerThan(local: PartnerPreferencesEntity): Boolean =
    version > local.version || (version == local.version && updatedAt > local.updatedAt)

/** Сервер может вернуть прежний канонический PK для той же пары/автора при первом push. */
private fun PartnerPreferencesEntity.isCanonicalCopyOf(local: PartnerPreferencesEntity): Boolean =
    id != local.id && copy(id = local.id) == local

private fun nextTimestamp(previous: Long?): Long {
    check(previous != Long.MAX_VALUE) { "Preference timestamp is exhausted" }
    return maxOf(currentTimeMillis(), previous?.plus(1) ?: 0)
}

private fun nextVersion(previous: Long): Long {
    check(previous in 1 until Long.MAX_VALUE) { "Preference version is exhausted" }
    return previous + 1
}

private val uuidPattern = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
private fun String.isUuid(): Boolean = uuidPattern.matches(this)

private fun PartnerPreferencesEntity.toDomain() = PartnerPreferences(
    id = id,
    pairId = pairId,
    ownerDeviceId = ownerDeviceId,
    fields = PreferenceFields(
        clothingSize = sizes,
        treats = treats,
        flowers = flowers,
        fragrances = fragrances,
        avoid = avoid,
        note = note,
        shoeSize = shoeSize,
        dislikedTreats = dislikedTreats,
        dislikedFlowers = dislikedFlowers,
        dislikedFragrances = dislikedFragrances,
        extra = Json.decodeFromString<Map<String, String>>(extra)
    ),
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    version = version
)

private fun PartnerPreferences.toEntity() = PartnerPreferencesEntity(
    id = id,
    pairId = pairId,
    ownerDeviceId = ownerDeviceId,
    sizes = fields.clothingSize,
    shoeSize = fields.shoeSize,
    treats = fields.treats,
    flowers = fields.flowers,
    fragrances = fields.fragrances,
    dislikedTreats = fields.dislikedTreats,
    dislikedFlowers = fields.dislikedFlowers,
    dislikedFragrances = fields.dislikedFragrances,
    extra = Json.encodeToString(fields.extra.entries.sortedBy { it.key }.associate { it.key to it.value }),
    avoid = fields.avoid,
    note = fields.note,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    version = version
)
