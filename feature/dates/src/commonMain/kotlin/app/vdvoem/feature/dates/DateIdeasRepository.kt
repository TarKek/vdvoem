package app.vdvoem.feature.dates

import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class DateDetails(
    val title: String,
    val description: String = "",
    val link: String = "",
    val costRub: Int? = null,
    val durationMinutes: Int? = null,
    val place: String = "",
    val category: DateCategory = DateCategory.OTHER,
    val atHome: Boolean = false,
    val note: String = ""
) {
    val valid: Boolean get() = title.isNotBlank() && (costRub == null || costRub >= 0) &&
        (durationMinutes == null || durationMinutes > 0) && validDateLink(link)
}

internal fun validDateLink(value: String): Boolean = value.isEmpty() || webLink.matches(value)

private val webLink = Regex("""https?://[\p{L}\p{N}.-]+(?::\d{1,5})?(?:[/?#][^\s]*)?""", RegexOption.IGNORE_CASE)

internal data class SharedDate(
    override val id: String,
    val details: DateDetails,
    val mine: Boolean,
    val version: Long
) : DateOption {
    override val category get() = details.category
    override val atHome get() = details.atHome
    override val budget: Budget
        get() {
            val price = details.costRub ?: return if (atHome) Budget.HOME else Budget.SPLURGE
            return when {
                price == 0 -> Budget.HOME
                price <= 1500 -> Budget.CHEAP
                price <= 5000 -> Budget.MEDIUM
                else -> Budget.SPLURGE
            }
        }
}

@Serializable
private data class DateFavorite(val dateId: String)

internal data class DateCollection(
    val access: PreferenceAccess,
    val dates: List<SharedDate>,
    /** id идеи → id личной отметки. */
    val favorites: Map<String, String>
)

internal class DateIdeasRepository(private val entries: PairEntryRepository) {
    private val json = Json { ignoreUnknownKeys = true }

    private inline fun <reified T> decode(payload: String): T? = try {
        json.decodeFromString<T>(payload)
    } catch (_: IllegalArgumentException) {
        null
    }

    fun observe(): Flow<DateCollection> = entries.observe("date", "favorite").map { feed ->
        val dates = feed.entries.filter { it.kind == "date" && it.shared }
            .sortedByDescending { it.updatedAt }.mapNotNull { entry ->
                val data = decode<DateDetails>(entry.payload)?.takeIf { it.valid } ?: return@mapNotNull null
                SharedDate(entry.id, data, entry.ownerDeviceId == feed.access.ownerDeviceId, entry.version)
            }
        val knownIds = dates.mapTo(mutableSetOf()) { it.id }
        DateIdeas.all.mapTo(knownIds) { it.id }
        val favorites = buildMap {
            for (entry in feed.entries) {
                if (entry.kind != "favorite" || entry.shared || entry.ownerDeviceId != feed.access.ownerDeviceId) continue
                val id = decode<DateFavorite>(entry.payload)?.dateId ?: continue
                if (id in knownIds) put(id, entry.id)
            }
        }
        DateCollection(feed.access, dates, favorites)
    }

    suspend fun save(collection: DateCollection, original: SharedDate?, details: DateDetails): Boolean {
        if (!details.valid || (original != null && original !in collection.dates)) return false
        return entries.save("date", original?.id ?: randomUuid(), json.encodeToString(details), true, collection.access)
    }

    suspend fun remove(collection: DateCollection, date: SharedDate): Boolean =
        date in collection.dates && entries.remove(date.id, collection.access)

    suspend fun toggleFavorite(collection: DateCollection, idea: DateOption): Boolean {
        if (idea is SharedDate && idea !in collection.dates) return false
        val mark = collection.favorites[idea.id]
        if (mark != null) return entries.remove(mark, collection.access)
        // Личная отметка не входит в дерево общих записей, в том числе для строковых id коллекции.
        return entries.save("favorite", randomUuid(), json.encodeToString(DateFavorite(idea.id)), false, collection.access)
    }
}
