package app.vdvoem.feature.support

import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val NEED = "need"
private const val ACK = "needAck"
internal const val NEED_NOTE_LIMIT = 240
private val wire = Json { encodeDefaults = true; ignoreUnknownKeys = true }

@Serializable
internal enum class NeedChoice { LISTEN, HUG, HELP, DISTRACT, SPACE, STAY }

@Serializable
internal data class NeedPayload(val choice: NeedChoice, val note: String)

@Serializable
private data class NeedAck(val version: Long)

internal data class NeedRequest(
    val id: String, val version: Long, val payload: NeedPayload, val noticed: Boolean = false,
    val replyId: String? = null
)

internal data class Needs(val access: PreferenceAccess, val mine: NeedRequest? = null, val partner: NeedRequest? = null) {
    val connected get() = access.connected && access.pairId.isNotBlank() && access.ownerDeviceId.isNotBlank()
}

internal sealed interface NeedChange {
    data class Share(val payload: NeedPayload) : NeedChange
    data object Close : NeedChange
    data object Notice : NeedChange
}

private inline fun <reified T> PairEntry.decode(): T? = try {
    wire.decodeFromString<T>(payload)
} catch (_: IllegalArgumentException) {
    null
}

private fun PairFeed.requests(): Needs {
    val state = Needs(access)
    if (!state.connected) return state
    val rows = entries.filter {
        it.shared && it.pairId == access.pairId && it.ownerDeviceId.isNotBlank() && it.id.isNotBlank() && it.version > 0
    }
    val order = compareBy(PairEntry::updatedAt, PairEntry::id)
    fun current(own: Boolean): NeedRequest? {
        val root = rows.filter {
            it.kind == NEED && it.parentId.isEmpty() && (it.ownerDeviceId == access.ownerDeviceId) == own
        }.maxWithOrNull(order) ?: return null
        val payload = root.decode<NeedPayload>()?.takeIf { it.note.length <= NEED_NOTE_LIMIT } ?: return null
        val replies = rows.filter {
            it.kind == ACK && it.parentId == root.id && it.ownerDeviceId != root.ownerDeviceId &&
                (own || it.ownerDeviceId == access.ownerDeviceId)
        }
        return NeedRequest(root.id, root.version, payload,
            noticed = replies.any { it.decode<NeedAck>()?.version == root.version },
            replyId = if (own) null else replies.maxWithOrNull(order)?.id)
    }
    return state.copy(mine = current(true), partner = current(false))
}

internal class NeedRepository(private val entries: PairEntryRepository) {
    fun observe() = entries.observe(NEED, ACK).map { it.requests() }.distinctUntilChanged()

    suspend fun apply(shown: Needs, change: NeedChange): Boolean {
        if (!shown.connected) return false
        // Пока открыта панель, могла смениться пара или версия просьбы.
        val now = observe().first()
        if (now.access != shown.access) return false
        val mine = now.mine
        return when (change) {
            is NeedChange.Share -> {
                val payload = change.payload.copy(note = change.payload.note.trim())
                if (mine != shown.mine || payload.note.length > NEED_NOTE_LIMIT || payload == mine?.payload) return false
                entries.save(NEED, mine?.id ?: randomUuid(), wire.encodeToString(payload), true, now.access)
            }
            NeedChange.Close -> mine != null && mine == shown.mine && entries.remove(mine.id, now.access)
            NeedChange.Notice -> {
                val partner = now.partner ?: return false
                if (partner != shown.partner || partner.noticed) return false
                entries.save(ACK, partner.replyId ?: randomUuid(), wire.encodeToString(NeedAck(partner.version)),
                    true, now.access, parentId = partner.id)
            }
        }
    }
}
