package app.vdvoem.feature.timetable.preparation

import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class PlanDetails(
    val title: String,
    val subject: String,
    val date: LocalDate,
    val exam: Boolean = true,
    val completed: Boolean = false,
    val links: List<String> = emptyList()
) {
    val valid get() = title.isNotBlank() && (!exam || subject.isNotBlank()) &&
        date.year in 1900..2100 && links.all(::validPreparationLink)
}

@Serializable
internal enum class TopicStatus { NOT_STARTED, STUDYING, DONE }

@Serializable
internal enum class Assignment { BOTH, ME, PARTNER }

@Serializable
internal data class TopicComment(val id: String, val authorDeviceId: String, val text: String)

/** В интерфейсе роли относительны устройству. В JSON они всегда привязаны к автору плана. */
@Serializable
internal data class TopicDetails(
    val title: String,
    @SerialName("planOwnerStatus") val mine: TopicStatus? = TopicStatus.NOT_STARTED,
    @SerialName("otherStatus") val partner: TopicStatus? = TopicStatus.NOT_STARTED,
    val links: List<String> = emptyList(),
    val comments: List<TopicComment> = emptyList()
) {
    val valid get() = title.isNotBlank() && (mine != null || partner != null) &&
        links.all(::validPreparationLink) && comments.all {
            it.id.isNotBlank() && it.authorDeviceId.isNotBlank() && it.text.isNotBlank()
        } && comments.distinctBy { it.id }.size == comments.size

    val assignment get() = when {
        mine == null -> Assignment.PARTNER
        partner == null -> Assignment.ME
        else -> Assignment.BOTH
    }

    val status: TopicStatus get() = when {
        mine == null -> partner ?: TopicStatus.NOT_STARTED
        partner == null -> mine
        mine == partner -> mine
        else -> TopicStatus.STUDYING
    }

    fun assign(to: Assignment) = copy(
        mine = if (to == Assignment.PARTNER) null else mine ?: TopicStatus.NOT_STARTED,
        partner = if (to == Assignment.ME) null else partner ?: TopicStatus.NOT_STARTED
    )

    fun orient(ownPlan: Boolean) = if (ownPlan) this else copy(mine = partner, partner = mine)
}

internal data class PreparationTopic(val id: String, val version: Long, val details: TopicDetails)

internal data class PreparationProgress(val done: Int, val total: Int) {
    val remaining get() = total - done
    val fraction get() = if (total == 0) 0f else done.toFloat() / total
}

internal data class PreparationPlan(
    val id: String,
    val version: Long,
    val ownPlan: Boolean,
    val details: PlanDetails,
    val topics: List<PreparationTopic>
) {
    val overall = progress { it.status }
    val mine = progress { it.mine }
    val partner = progress { it.partner }

    private fun progress(status: (TopicDetails) -> TopicStatus?): PreparationProgress {
        val assigned = topics.mapNotNull { status(it.details) }
        return PreparationProgress(assigned.count { it == TopicStatus.DONE }, assigned.size)
    }

    fun topic(id: String?) = topics.firstOrNull { it.id == id }
}

internal data class PreparationFeed(val access: PreferenceAccess, val plans: List<PreparationPlan>)

private val webAddress = Regex("""https?://[\p{L}\p{N}.-]+(?::\d{1,5})?(?:[/?#][^\s\\]*)?""", RegexOption.IGNORE_CASE)

internal fun validPreparationLink(text: String): Boolean = webAddress.matches(text) &&
    text.none { it.isWhitespace() || it.isISOControl() } &&
    text.substringAfter("://").takeWhile { it !in "/:?#" }.any { it.isLetterOrDigit() }

internal fun preparationLinks(text: String): List<String> =
    text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/** Темы хранятся отдельно, удаление плана и его дочерних записей выполняет PairEntryRepository. */
class PreparationRepository(private val entries: PairEntryRepository) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private inline fun <reified T> PairEntry.decode(): T? = try {
        json.decodeFromString<T>(payload)
    } catch (_: IllegalArgumentException) {
        null
    }

    internal fun observe(): Flow<PreparationFeed> = entries.observe("plan", "topic").map { feed ->
        val shared = feed.entries.filter { it.shared }
        val children = shared.filter { it.kind == "topic" }.groupBy { it.parentId }
        val plans = shared.filter { it.kind == "plan" && it.parentId.isEmpty() }.mapNotNull { row ->
            val plan = row.decode<PlanDetails>()?.takeIf { it.valid } ?: return@mapNotNull null
            val own = row.ownerDeviceId == feed.access.ownerDeviceId
            val topics = children[row.id].orEmpty().mapNotNull { child ->
                child.decode<TopicDetails>()?.takeIf { it.valid }?.let { details ->
                    PreparationTopic(child.id, child.version, details.orient(own))
                }
            }.sortedWith(compareBy({ it.details.title.lowercase() }, { it.id }))
            PreparationPlan(row.id, row.version, own, plan, topics)
        }.sortedWith(compareBy({ it.details.completed }, { it.details.date }, { it.details.title }, { it.id }))
        PreparationFeed(feed.access, plans)
    }

    internal suspend fun savePlan(access: PreferenceAccess, id: String, details: PlanDetails): Boolean =
        details.valid && entries.save("plan", id, json.encodeToString(details), shared = true, access = access)

    internal suspend fun saveTopic(
        access: PreferenceAccess, plan: PreparationPlan, id: String, details: TopicDetails
    ): Boolean = !plan.details.completed && details.valid && entries.save(
        "topic", id, json.encodeToString(details.orient(plan.ownPlan)),
        shared = true, access = access, parentId = plan.id
    )

    internal suspend fun removePlan(access: PreferenceAccess, plan: PreparationPlan) = entries.remove(plan.id, access)

    internal suspend fun removeTopic(access: PreferenceAccess, plan: PreparationPlan, topic: PreparationTopic) =
        !plan.details.completed && topic in plan.topics && entries.remove(topic.id, access)
}
