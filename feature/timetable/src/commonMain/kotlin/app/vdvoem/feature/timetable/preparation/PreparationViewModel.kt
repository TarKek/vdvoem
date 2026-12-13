package app.vdvoem.feature.timetable.preparation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.time.Dates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal sealed class PreparationDraft {
    abstract val id: String
    abstract val version: Long?

    @Serializable
    data class Plan(
        override val id: String = randomUuid(),
        override val version: Long? = null,
        val title: String = "",
        val subject: String = "",
        val exam: Boolean = true,
        val date: LocalDate = Dates.today(),
        val links: String = ""
    ) : PreparationDraft()

    @Serializable
    data class Topic(
        override val id: String = randomUuid(),
        override val version: Long? = null,
        val title: String = "",
        val assignment: Assignment = Assignment.BOTH,
        val links: String = ""
    ) : PreparationDraft()

    @Serializable
    data class Comment(
        override val id: String = randomUuid(),
        override val version: Long? = null,
        val text: String = ""
    ) : PreparationDraft()
}

internal fun PreparationPlan.draft() = PreparationDraft.Plan(
    id, version, details.title, details.subject, details.exam, details.date, details.links.joinToString("\n")
)

internal fun PreparationTopic.draft() = PreparationDraft.Topic(
    id, version, details.title, details.assignment, details.links.joinToString("\n")
)

@Serializable
internal data class PreparationPage(
    val ownerId: String = "",
    val pairId: String = "",
    val planId: String? = null,
    val topicId: String? = null,
    val draft: PreparationDraft? = null
)

internal enum class PreparationError { SAVE, CHANGED, REMOVED }

internal data class PreparationUiState(
    val feed: PreparationFeed? = null,
    val page: PreparationPage = PreparationPage(),
    val loadFailed: Boolean = false,
    val saving: Boolean = false,
    val error: PreparationError? = null
) {
    val plan = feed?.plans?.firstOrNull { it.id == page.planId }
    val topic = plan?.topic(page.topicId)
}

internal sealed interface PreparationAction {
    data class Open(val planId: String? = null, val topicId: String? = null) : PreparationAction
    data class Edit(val draft: PreparationDraft?) : PreparationAction
    data class Status(val mine: Boolean, val status: TopicStatus) : PreparationAction
    data object ToggleCompleted : PreparationAction
    data object Save : PreparationAction
    data object Delete : PreparationAction
    data object Retry : PreparationAction
    data object ClearError : PreparationAction
}

class PreparationViewModel(
    private val repository: PreparationRepository,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val restored = savedStateHandle.get<String>(PAGE)?.let {
        runCatching { json.decodeFromString<PreparationPage>(it) }.getOrNull()
    }
    private val ui = MutableStateFlow(PreparationUiState(page = restored ?: PreparationPage()))
    internal val state = ui.asStateFlow()
    private var subscription: Job? = null

    init { observe() }

    private fun show(next: PreparationUiState) {
        if (next.page != ui.value.page) savedStateHandle[PAGE] = json.encodeToString(next.page)
        ui.value = next
    }

    private fun observe() {
        subscription?.cancel()
        show(ui.value.copy(loadFailed = false))
        subscription = viewModelScope.launch {
            try {
                repository.observe().collect { feed ->
                    val old = ui.value
                    val page = old.page
                    val access = feed.access
                    if (page.ownerId != access.ownerDeviceId || page.pairId != access.pairId ||
                        (old.feed != null && old.feed.access != access)) {
                        show(PreparationUiState(feed, PreparationPage(access.ownerDeviceId, access.pairId)))
                        return@collect
                    }
                    val next = old.copy(feed = feed)
                    val validPage = when {
                        page.planId != null && next.plan == null -> page.copy(planId = null, topicId = null, draft = null)
                        page.topicId != null && next.topic == null -> page.copy(topicId = null, draft = null)
                        else -> page
                    }
                    show(if (validPage == page || old.saving) next else next.copy(page = validPage, error = PreparationError.REMOVED))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                show(ui.value.copy(feed = null, loadFailed = true, saving = false))
            }
        }
    }

    internal fun act(action: PreparationAction) {
        val current = ui.value
        if (current.saving) return
        val page = current.page
        when (action) {
            PreparationAction.Retry -> observe()
            PreparationAction.ClearError -> show(current.copy(error = null))
            is PreparationAction.Open -> show(current.copy(
                page = page.copy(planId = action.planId, topicId = action.topicId, draft = null), error = null
            ))
            is PreparationAction.Edit -> show(current.copy(page = page.copy(draft = action.draft), error = null))
            else -> write(current, action)
        }
    }

    private fun write(current: PreparationUiState, action: PreparationAction) {
        val access = current.feed?.access ?: return
        val plan = current.plan
        val topic = current.topic
        val draft = current.page.draft
        val deleting = action == PreparationAction.Delete
        var target = current.page.copy(draft = null)
        val operation: suspend () -> Boolean = when (action) {
            PreparationAction.ToggleCompleted -> {
                if (plan == null) return
                val updated = plan.details.copy(completed = !plan.details.completed)
                suspend { repository.savePlan(access, plan.id, updated) }
            }
            is PreparationAction.Status -> {
                if (plan == null || topic == null) return
                val details = topic.details
                val updated = if (action.mine && details.mine != null) details.copy(mine = action.status)
                    else if (!action.mine && details.partner != null) details.copy(partner = action.status)
                    else return
                suspend { repository.saveTopic(access, plan, topic.id, updated) }
            }
            PreparationAction.Save, PreparationAction.Delete -> {
                if (draft == null || (deleting && draft.version == null)) return
                // Не заменяем уже полученные правки партнёра старым снимком редактора.
                val version = if (draft is PreparationDraft.Plan) plan?.version else topic?.version
                if (draft.version != null && draft.version != version ||
                    draft !is PreparationDraft.Plan && plan?.details?.completed == true) {
                    show(current.copy(error = PreparationError.CHANGED))
                    return
                }
                when (draft) {
                    is PreparationDraft.Plan -> {
                        if (draft.version != null && draft.id != plan?.id) return
                        target = target.copy(planId = if (deleting) null else draft.id, topicId = null)
                        val details = PlanDetails(draft.title.trim(), draft.subject.trim(), draft.date,
                            draft.exam, plan?.details?.completed == true, preparationLinks(draft.links))
                        suspend {
                            if (deleting && plan != null) repository.removePlan(access, plan)
                            else repository.savePlan(access, draft.id, details)
                        }
                    }
                    is PreparationDraft.Topic -> {
                        if (plan == null || (draft.version != null && draft.id != topic?.id)) return
                        target = target.copy(topicId = if (deleting) null else draft.id)
                        val details = (topic?.details ?: TopicDetails(draft.title)).assign(draft.assignment)
                            .copy(title = draft.title.trim(), links = preparationLinks(draft.links))
                        suspend {
                            if (deleting && topic != null) repository.removeTopic(access, plan, topic)
                            else repository.saveTopic(access, plan, draft.id, details)
                        }
                    }
                    is PreparationDraft.Comment -> {
                        if (plan == null || topic == null) return
                        val comments = topic.details.comments
                        val message = TopicComment(draft.id, access.ownerDeviceId, draft.text.trim())
                        val updated = when {
                            draft.version == null -> comments + message
                            comments.none { it.id == draft.id && it.authorDeviceId == access.ownerDeviceId } -> return
                            deleting -> comments.filterNot { it.id == draft.id }
                            else -> comments.map { if (it.id == draft.id) message else it }
                        }
                        suspend { repository.saveTopic(access, plan, topic.id, topic.details.copy(comments = updated)) }
                    }
                }
            }
            else -> return
        }
        show(current.copy(saving = true, error = null))
        viewModelScope.launch {
            val saved = try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            val latest = ui.value
            if (latest.saving && latest.feed?.access == access) {
                show(if (saved) latest.copy(page = target, saving = false)
                    else latest.copy(saving = false, error = PreparationError.SAVE))
            }
        }
    }

    private companion object { const val PAGE = "preparation.page" }
}
