package app.vdvoem.feature.timetable.packing

import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val TITLE_LIMIT = 120

/** OWNER в хранилище — создатель, в интерфейсе — пользователь этого устройства. */
@Serializable
internal enum class Responsibility {
    OWNER, OTHER, BOTH, NONE;

    fun orient(creator: Boolean) = when {
        creator -> this
        this == OWNER -> OTHER
        this == OTHER -> OWNER
        else -> this
    }
}

@Serializable
internal data class PackingDetails(
    val title: String,
    val date: LocalDate,
    val assignment: Responsibility,
    val lessonId: String? = null
) {
    val valid get() = title.isNotBlank() && title.length <= TITLE_LIMIT && date.year in 1900..2100 &&
        (lessonId == null || lessonId.isNotBlank() && lessonId.length <= 128)
}

@Serializable
private data class Packed(val packed: Boolean)

@Serializable
internal data class PackingRevision(val id: String, val version: Long, val updatedAt: Long, val owner: String)

internal data class PackingItem(
    val revision: PackingRevision,
    val details: PackingDetails,
    val myMarkId: String?,
    val mine: Boolean,
    val partner: Boolean
) {
    val ready get() = when (details.assignment) {
        Responsibility.OWNER -> mine
        Responsibility.OTHER -> partner
        Responsibility.BOTH -> mine && partner
        Responsibility.NONE -> mine || partner
    }
}

internal data class PackingFeed(val access: PreferenceAccess, val items: List<PackingItem>) {
    fun on(date: LocalDate) = items.filter { it.details.date == date }
        .sortedWith(compareBy({ it.details.title.lowercase() }, { it.revision.id }))

    val previous = items.sortedByDescending { it.revision.updatedAt }.map { it.details.title }
        .distinctBy { it.lowercase() }
}

internal enum class PackingError { READ, WRITE, CHANGED, REMOVED }

internal class PackingRepository(private val entries: PairEntryRepository) {
    private val json = Json { ignoreUnknownKeys = true }

    private inline fun <reified T> PairEntry.decode(): T? = try {
        json.decodeFromString<T>(payload)
    } catch (_: IllegalArgumentException) {
        null
    }

    fun observe() = entries.observe("packing", "packed").map { source ->
        val me = source.access.ownerDeviceId
        val rows = source.entries.filter { it.shared && it.ownerDeviceId.isNotBlank() }
        val children = rows.filter { it.kind == "packed" }.groupBy { it.parentId }
        val items = rows.filter { it.kind == "packing" && it.parentId.isEmpty() }.mapNotNull { root ->
            val data = root.decode<PackingDetails>()?.takeIf { it.valid } ?: return@mapNotNull null
            val marks = children[root.id].orEmpty().sortedWith(
                compareByDescending<PairEntry> { it.updatedAt }.thenByDescending { it.version }.thenBy { it.id }
            )
            val myMark = marks.firstOrNull { it.ownerDeviceId == me }
            val partnerMark = marks.firstOrNull { it.ownerDeviceId != me }
            PackingItem(
                PackingRevision(root.id, root.version, root.updatedAt, root.ownerDeviceId),
                data.copy(assignment = data.assignment.orient(root.ownerDeviceId == me)),
                myMark?.id, myMark?.decode<Packed>()?.packed == true, partnerMark?.decode<Packed>()?.packed == true
            )
        }
        PackingFeed(source.access, items)
    }

    // Перечитываем перед записью. Изменение отметок не делает черновик самой вещи устаревшим.
    private suspend fun write(
        access: PreferenceAccess, revision: PackingRevision?, block: suspend (PackingItem?) -> Boolean
    ): PackingError? {
        val current = observe().first()
        if (access != current.access) return PackingError.CHANGED
        val item = current.items.find { it.revision.id == revision?.id }
        if (revision != null && item == null) return PackingError.REMOVED
        if (revision != item?.revision) return PackingError.CHANGED
        return if (block(item)) null else PackingError.WRITE
    }

    suspend fun save(access: PreferenceAccess, revision: PackingRevision?, details: PackingDetails) =
        write(access, revision) {
            val creator = revision == null || revision.owner == access.ownerDeviceId
            val stored = details.copy(title = details.title.trim(), assignment = details.assignment.orient(creator))
            stored.valid && entries.save("packing", revision?.id ?: randomUuid(), json.encodeToString(stored), true, access)
        }

    suspend fun mark(access: PreferenceAccess, revision: PackingRevision, checked: Boolean) =
        write(access, revision) { item ->
            requireNotNull(item).mine == checked || entries.save(
                "packed", item.myMarkId ?: randomUuid(), json.encodeToString(Packed(checked)), true, access, revision.id
            )
        }

    suspend fun remove(access: PreferenceAccess, revision: PackingRevision) =
        write(access, revision) { entries.remove(revision.id, access) }
}
