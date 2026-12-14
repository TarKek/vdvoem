@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.vdvoem.feature.timetable.preparation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.components.EmptyState
import app.vdvoem.core.ui.components.InfoPill
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemButton
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemFilterChip
import app.vdvoem.core.ui.components.VdvoemTextButton
import app.vdvoem.core.ui.platform.PlatformBackHandler
import app.vdvoem.core.ui.platform.rememberPlatformActions
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.timetable.resources.*
import app.vdvoem.feature.timetable.resources.Res as R
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun PreparationScreen(subjects: List<String>, modifier: Modifier = Modifier) {
    val viewModel: PreparationViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val platform = rememberPlatformActions()
    PlatformBackHandler(enabled = state.plan != null && state.page.draft == null) {
        viewModel.act(state.backAction())
    }
    PreparationContent(state, viewModel::act, platform::openUrl, modifier, subjects)
}

private fun PreparationUiState.backAction() = PreparationAction.Open(if (topic != null) plan?.id else null)

@Composable
private fun PreparationContent(
    state: PreparationUiState,
    act: (PreparationAction) -> Unit,
    openUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    subjects: List<String> = emptyList()
) {
    val feed = state.feed
    val plan = state.plan
    val topic = state.topic
    val draft = state.page.draft
    val plansScroll = rememberLazyListState()
    val topicsScroll = key(plan?.id) { rememberLazyListState() }
    val commentsScroll = key(topic?.id) { rememberLazyListState() }
    var remainingOnly by rememberSaveable(plan?.id) { mutableStateOf(false) }
    var confirmFinish by rememberSaveable(plan?.id) { mutableStateOf(false) }
    val messages = remember { SnackbarHostState() }
    if (state.error != null && draft == null) {
        val message = stringResource(state.error.label())
        LaunchedEffect(message) {
            messages.showSnackbar(message)
            act(PreparationAction.ClearError)
        }
    }
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = when { topic != null -> commentsScroll; plan != null -> topicsScroll; else -> plansScroll },
            contentPadding = PaddingValues(start = VdvoemSpacing.screenHorizontal, end = VdvoemSpacing.screenHorizontal,
                top = VdvoemSpacing.sm, bottom = VdvoemSpacing.listBottom),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
        ) {
            when {
                state.loadFailed -> item {
                    EmptyState(Icons.Filled.MenuBook, stringResource(R.string.prep_load_error),
                        stringResource(R.string.prep_try_again), actionLabel = stringResource(R.string.prep_retry),
                        onAction = { act(PreparationAction.Retry) })
                }
                feed == null -> item { CircularProgressIndicator() }
                plan == null -> plans(feed, act)
                else -> {
                    item("navigation") {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            VdvoemTextButton(onClick = { act(state.backAction()) }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                                Text(stringResource(if (topic == null) R.string.prep_plans else R.string.prep_to_plan))
                            }
                            if (topic == null || !plan.details.completed) {
                                VdvoemTextButton(onClick = { act(PreparationAction.Edit(topic?.draft() ?: plan.draft())) }) {
                                    Text(stringResource(if (topic == null) R.string.prep_edit_plan else R.string.prep_edit_topic))
                                }
                            }
                        }
                    }
                    if (topic == null) {
                        planDetails(plan, act, openUrl, remainingOnly, { remainingOnly = !remainingOnly }) {
                            if (!plan.details.completed && plan.overall.remaining > 0) confirmFinish = true
                            else act(PreparationAction.ToggleCompleted)
                        }
                    } else {
                        topicDetails(topic, plan.details.completed, feed.access.ownerDeviceId, act, openUrl)
                    }
                }
            }
        }
        if (state.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        SnackbarHost(messages, Modifier.align(Alignment.BottomCenter))
    }
    if (feed != null && draft != null) {
        key(draft.id) { PreparationEditor(draft, subjects, state.saving, state.error, act) }
    }
    if (confirmFinish && plan != null && !plan.details.completed) {
        PreparationConfirm(R.string.prep_finish, R.string.prep_finish_message, { confirmFinish = false }) {
            confirmFinish = false
            act(PreparationAction.ToggleCompleted)
        }
    }
}

private fun LazyListScope.plans(feed: PreparationFeed, act: (PreparationAction) -> Unit) {
    val create = { act(PreparationAction.Edit(PreparationDraft.Plan())) }
    if (feed.plans.isEmpty()) {
        item("empty") {
            EmptyState(Icons.Filled.School, stringResource(R.string.prep_empty), stringResource(R.string.prep_empty_hint),
                actionLabel = stringResource(R.string.prep_add_plan), onAction = create)
        }
        return
    }
    item("plans") {
        SectionHeader(stringResource(R.string.prep_plans)) { AddButton(R.string.prep_add_plan, create) }
    }
    items(feed.plans, key = { it.id }) { plan ->
        VdvoemCard(onClick = { act(PreparationAction.Open(plan.id)) }) {
            CardTitle(plan.details.title)
            PlanSubtitle(plan.details)
            if (plan.details.completed) InfoPill(stringResource(R.string.prep_completed), icon = Icons.Filled.Check)
            else ProgressLine(R.string.prep_overall, plan.overall)
        }
    }
}

private fun LazyListScope.planDetails(
    plan: PreparationPlan, act: (PreparationAction) -> Unit, openUrl: (String) -> Unit,
    remainingOnly: Boolean, toggleRemaining: () -> Unit, finish: () -> Unit
) {
    val completed = plan.details.completed
    val add = { act(PreparationAction.Edit(PreparationDraft.Topic())) }
    item("plan") {
        VdvoemCard {
            SectionHeader(plan.details.title)
            PlanSubtitle(plan.details)
            if (completed) InfoPill(stringResource(R.string.prep_completed), icon = Icons.Filled.Check)
            ProgressLine(R.string.prep_overall, plan.overall)
            ProgressLine(R.string.prep_mine, plan.mine)
            ProgressLine(R.string.prep_partner, plan.partner)
            VdvoemTextButton(onClick = finish) {
                Text(stringResource(if (completed) R.string.prep_reopen else R.string.prep_finish))
            }
        }
    }
    links(plan.details.links, openUrl)
    if (plan.topics.isEmpty() && !completed) {
        item("empty-topics") {
            EmptyState(Icons.Filled.MenuBook, stringResource(R.string.prep_no_topics), stringResource(R.string.prep_topics_hint),
                actionLabel = stringResource(R.string.prep_add_topic), onAction = add)
        }
        return
    }
    item("topics") {
        SectionHeader(stringResource(R.string.prep_topics)) {
            if (!completed) AddButton(R.string.prep_add_topic, add)
        }
        if (plan.topics.isNotEmpty()) {
            VdvoemFilterChip(selected = remainingOnly, onClick = toggleRemaining,
                label = { Text(stringResource(R.string.prep_remaining, plan.overall.remaining)) })
        }
    }
    val visible = if (remainingOnly) plan.topics.filter { it.details.status != TopicStatus.DONE } else plan.topics
    if (visible.isEmpty()) item("nothing-left") {
        Text(stringResource(if (remainingOnly) R.string.prep_all_done else R.string.prep_no_topics))
    }
    items(visible, key = { it.id }) { topic ->
        VdvoemCard(onClick = { act(PreparationAction.Open(plan.id, topic.id)) }) {
            CardTitle(topic.details.title)
            TopicLabels(topic.details)
        }
    }
}

private fun LazyListScope.topicDetails(
    topic: PreparationTopic, completed: Boolean, owner: String,
    act: (PreparationAction) -> Unit, openUrl: (String) -> Unit
) {
    val details = topic.details
    item("status") {
        VdvoemCard {
            SectionHeader(details.title)
            TopicLabels(details)
            details.mine?.let { status ->
                StatusChoices(R.string.prep_mine, status, completed) { act(PreparationAction.Status(true, it)) }
            }
            details.partner?.let { status ->
                StatusChoices(R.string.prep_partner, status, completed) { act(PreparationAction.Status(false, it)) }
            }
        }
    }
    links(details.links, openUrl)
    item("comments") {
        SectionHeader(stringResource(R.string.prep_comments)) {
            if (!completed) AddButton(R.string.prep_add_comment) { act(PreparationAction.Edit(PreparationDraft.Comment())) }
        }
        if (details.comments.isEmpty()) Text(stringResource(R.string.prep_no_comments), style = MaterialTheme.typography.bodyMedium)
    }
    items(details.comments, key = { "comment-${it.id}" }) { comment ->
        val mine = comment.authorDeviceId == owner
        VdvoemCard {
            Text(stringResource(if (mine) R.string.prep_mine else R.string.prep_partner), style = MaterialTheme.typography.labelLarge)
            Text(comment.text, style = MaterialTheme.typography.bodyLarge)
            if (mine && !completed) {
                VdvoemTextButton(onClick = {
                    act(PreparationAction.Edit(PreparationDraft.Comment(comment.id, topic.version, comment.text)))
                }) { Text(stringResource(R.string.prep_edit_comment)) }
            }
        }
    }
}

private fun LazyListScope.links(links: List<String>, openUrl: (String) -> Unit) {
    if (links.isEmpty()) return
    item("materials") { SectionHeader(stringResource(R.string.prep_materials)) }
    items(links.distinct(), key = { "url-$it" }) { url ->
        VdvoemTextButton(onClick = { openUrl(url) }) {
            Icon(Icons.Filled.OpenInNew, null)
            Text(url, Modifier.padding(start = VdvoemSpacing.sm))
        }
    }
}

@Composable
private fun AddButton(label: StringResource, add: () -> Unit) {
    VdvoemButton(onClick = add) {
        Icon(Icons.Filled.Add, null)
        Text(stringResource(label), Modifier.padding(start = VdvoemSpacing.xs))
    }
}

@Composable
private fun CardTitle(title: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
    }
}

@Composable
private fun PlanSubtitle(details: PlanDetails) {
    val type = stringResource(if (details.exam) R.string.prep_exam else R.string.prep_event)
    Text(listOf(type, details.subject, Dates.format(details.date)).filter { it.isNotBlank() }.joinToString(" · "),
        modifier = Modifier.padding(vertical = VdvoemSpacing.xs), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ProgressLine(label: StringResource, progress: PreparationProgress) {
    Column(Modifier.fillMaxWidth().padding(vertical = VdvoemSpacing.xs), verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)) {
        Text(if (progress.total == 0) stringResource(R.string.prep_no_assignment, stringResource(label))
            else stringResource(R.string.prep_progress, stringResource(label), progress.done, progress.total),
            style = MaterialTheme.typography.labelLarge)
        if (progress.total != 0) LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun TopicLabels(details: TopicDetails) {
    FlowRow(Modifier.padding(top = VdvoemSpacing.sm), horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)) {
        InfoPill(stringResource(details.assignment.label()))
        InfoPill(stringResource(details.status.label()))
    }
}

internal fun Assignment.label() = when (this) {
    Assignment.BOTH -> R.string.prep_both
    Assignment.ME -> R.string.prep_mine
    Assignment.PARTNER -> R.string.prep_partner
}

private fun TopicStatus.label() = when (this) {
    TopicStatus.NOT_STARTED -> R.string.prep_not_started
    TopicStatus.STUDYING -> R.string.prep_studying
    TopicStatus.DONE -> R.string.prep_done
}

@Composable
private fun StatusChoices(label: StringResource, status: TopicStatus, completed: Boolean, change: (TopicStatus) -> Unit) {
    Text(stringResource(label), Modifier.padding(top = VdvoemSpacing.md).semantics { heading() },
        style = MaterialTheme.typography.titleSmall)
    if (completed) InfoPill(stringResource(status.label()))
    else FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        TopicStatus.entries.forEach { choice ->
            VdvoemFilterChip(selected = status == choice, onClick = { if (status != choice) change(choice) },
                label = { Text(stringResource(choice.label())) })
        }
    }
}

private val previewPlan = PreparationPlan("p", 1, true,
    PlanDetails("Вступительный экзамен", "Математика", LocalDate(2027, 6, 3)),
    listOf(PreparationTopic("t", 1, TopicDetails("Тригонометрия", TopicStatus.DONE, TopicStatus.STUDYING,
        listOf("https://example.org"), listOf(TopicComment("c", "a", "Повторим формулы вместе?")))),
        PreparationTopic("u", 1, TopicDetails("Производные", null, TopicStatus.DONE))))

@Preview(showBackground = true)
@Composable
private fun PreparationListPreview() = VdvoemTheme {
    PreparationContent(PreparationUiState(PreparationFeed(PreferenceAccess("a"), listOf(previewPlan))), {}, {})
}

@Preview(showBackground = true)
@Composable
private fun PreparationPlanPreview() = VdvoemTheme(darkTheme = true) {
    PreparationContent(PreparationUiState(PreparationFeed(PreferenceAccess("a"), listOf(previewPlan)),
        PreparationPage(planId = "p")), {}, {})
}

@Preview(showBackground = true, widthDp = 320)
@Composable
private fun PreparationTopicPreview() {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.8f)) {
        VdvoemTheme {
            PreparationContent(PreparationUiState(PreparationFeed(PreferenceAccess("a"), listOf(previewPlan)),
                PreparationPage(planId = "p", topicId = "t")), {}, {})
        }
    }
}
