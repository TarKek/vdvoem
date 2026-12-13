@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.vdvoem.feature.timetable

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.plusDays
import app.vdvoem.core.ui.components.*
import app.vdvoem.core.ui.platform.rememberPlatformActions
import app.vdvoem.core.ui.theme.*
import app.vdvoem.feature.timetable.resources.*
import app.vdvoem.feature.timetable.resources.Res as R
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun HomeworkScreen(modifier: Modifier = Modifier, viewModel: HomeworkViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val now by viewModel.clock.collectAsStateWithLifecycle(state.now)
    HomeworkList(state, now, modifier, { subject, period ->
        val due = when (period) {
            HomeworkPeriod.TODAY -> now.date
            HomeworkPeriod.TOMORROW -> now.date.plusDays(1)
            else -> null
        }
        viewModel.add(subject = subject, dueDate = due)
    }, { viewModel.show(it) }, viewModel::reload)
    if (state.host == null) HomeworkDialogs(state, viewModel)
}

/** Вызывать внутри VdvoemCard урока, передавая выбранную дату расписания. */
@Composable
fun LessonHomework(
    lesson: Lesson,
    date: LocalDate,
    modifier: Modifier = Modifier
) {
    if (LocalInspectionMode.current) {
        LessonActions(emptyList(), modifier, {}, {})
        return
    }
    val viewModel: HomeworkViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val host = Occurrence(lesson.id, date)
    when {
        state.loadFailed -> HomeworkRetry(viewModel::reload)
        state.feed != null -> LessonActions(
            state.items.filter { it.payload.belongsTo(lesson, date) }, modifier,
            onAdd = { viewModel.add(lesson, date) }, onShow = { viewModel.show(it, host) }
        )
    }
    if (state.host == host) HomeworkDialogs(state, viewModel)
}

@Composable
private fun LessonActions(items: List<Homework>, modifier: Modifier, onAdd: () -> Unit, onShow: (Homework) -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)) {
        if (items.isNotEmpty()) {
            val done = items.count { it.myStatus == HomeworkStatus.DONE }
            InfoPill(stringResource(R.string.homework_lesson_summary, done, items.size), icon = Icons.Filled.Assignment)
            items.forEach { item ->
                VdvoemTextButton(onClick = { onShow(item) }, modifier = Modifier.fillMaxWidth()) {
                    Text(item.payload.summary(), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                }
            }
        }
        VdvoemTextButton(onClick = onAdd) {
            Icon(Icons.Filled.Add, null)
            Text(stringResource(R.string.homework_lesson_add))
        }
    }
}

@Composable
private fun HomeworkList(
    state: HomeworkState,
    now: LocalDateTime,
    modifier: Modifier,
    add: (String?, HomeworkPeriod) -> Unit,
    show: (Homework) -> Unit,
    retry: () -> Unit
) {
    var period by rememberSaveable { mutableStateOf(HomeworkPeriod.ALL.name) }
    var subject by rememberSaveable { mutableStateOf<String?>(null) }
    val subjects = remember(state.items) { state.items.map { it.payload.subject }.distinct().sorted() }
    val filter = subject?.takeIf { it in subjects }
    val visible = remember(state.items, period, filter, now) {
        state.items.filtered(HomeworkPeriod.valueOf(period), filter, now)
    }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = VdvoemSpacing.screenHorizontal, end = VdvoemSpacing.screenHorizontal,
            bottom = VdvoemSpacing.listBottom, top = VdvoemSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        item { SectionHeader(stringResource(R.string.homework_title)) }
        when {
            state.loadFailed -> item { HomeworkRetry(retry) }
            state.feed == null -> item { CircularProgressIndicator() }
            state.items.isEmpty() -> item {
                EmptyState(Icons.Filled.Assignment, stringResource(R.string.homework_empty),
                    stringResource(R.string.homework_hint), actionLabel = stringResource(R.string.homework_add),
                    onAction = { add(null, HomeworkPeriod.ALL) })
            }
            else -> {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                        HomeworkPeriod.entries.forEach { p ->
                            val label = when (p) {
                                HomeworkPeriod.ALL -> R.string.homework_all
                                HomeworkPeriod.TODAY -> R.string.homework_today
                                HomeworkPeriod.TOMORROW -> R.string.homework_tomorrow
                                HomeworkPeriod.OVERDUE -> R.string.homework_overdue
                            }
                            VdvoemFilterChip(period == p.name, { period = p.name }, { Text(stringResource(label)) })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)) {
                        SubjectChooser(subjects, filter ?: stringResource(R.string.homework_all_subjects), true) {
                            subject = it
                        }
                        VdvoemButton(onClick = { add(filter, HomeworkPeriod.valueOf(period)) }) {
                            Text(stringResource(R.string.homework_add))
                        }
                    }
                }
                if (visible.isEmpty()) item {
                    EmptyState(Icons.Filled.FilterList, stringResource(R.string.homework_no_match),
                        stringResource(R.string.homework_change_filter), actionLabel = stringResource(R.string.homework_clear),
                        onAction = { period = HomeworkPeriod.ALL.name; subject = null })
                }
                items(visible, key = { it.id }) { item ->
                    VdvoemCard(onClick = { show(item) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.payload.subject, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                        }
                        Text(item.payload.summary(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(item.payload.dueLabel(), style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs),
                            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)) {
                            InfoPill(stringResource(item.myStatus.label()))
                            if (item.overdue(now)) InfoPill(stringResource(R.string.homework_late), icon = Icons.Filled.Schedule)
                            if (item.shared) InfoPill(stringResource(item.visibility()))
                            if (item.payload.photos.isNotEmpty() && item.payload.text.isNotBlank()) {
                                InfoPill(stringResource(R.string.homework_photo_count, item.payload.photos.size))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SubjectChooser(subjects: List<String>, label: String, allowAll: Boolean, choose: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    VdvoemOutlinedButton(onClick = { expanded = true }) {
        Icon(Icons.Filled.ArrowDropDown, null)
        Text(label)
    }
    if (expanded) VdvoemAlertDialog(
        onDismissRequest = { expanded = false },
        title = { Text(stringResource(R.string.homework_choose_subject)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (allowAll) VdvoemTextButton(onClick = { expanded = false; choose(null) }) {
                    Text(stringResource(R.string.homework_all_subjects))
                }
                subjects.forEach { name ->
                    VdvoemTextButton(onClick = { expanded = false; choose(name) }) { Text(name) }
                }
            }
        },
        confirmButton = { VdvoemTextButton(onClick = { expanded = false }) { Text(stringResource(R.string.timetable_cancel)) } }
    )
}

@Composable
private fun HomeworkRetry(retry: () -> Unit) {
    Column {
        HomeworkError(R.string.homework_load_error)
        VdvoemTextButton(onClick = retry) { Text(stringResource(R.string.homework_retry)) }
    }
}

@Composable
internal fun HomeworkError(error: StringResource) {
    Text(stringResource(error), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium, color = adaptiveContentColor(MaterialTheme.colorScheme.error))
}

@Composable
private fun HomeworkPayload.summary() = text.ifBlank { stringResource(R.string.homework_photo_count, photos.size) }

@Composable
internal fun HomeworkPayload.dueLabel(): String = if (dueMinute == null) {
    stringResource(R.string.homework_due, Dates.format(dueDate))
} else stringResource(R.string.homework_due_time, Dates.format(dueDate), Lesson.formatMinute(dueMinute))

private fun Homework.visibility() = when {
    !mine -> R.string.homework_from_partner
    shared -> R.string.homework_shared
    else -> R.string.homework_private
}

private fun HomeworkStatus.label() = when (this) {
    HomeworkStatus.TODO -> R.string.homework_todo
    HomeworkStatus.IN_PROGRESS -> R.string.homework_progress
    HomeworkStatus.DONE -> R.string.homework_done
}

@Composable
internal fun StatusChoices(selected: HomeworkStatus, enabled: Boolean, select: (HomeworkStatus) -> Unit) {
    Text(stringResource(R.string.homework_status), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        HomeworkStatus.entries.forEach { status ->
            VdvoemFilterChip(selected == status, { select(status) }, { Text(stringResource(status.label())) }, enabled = enabled)
        }
    }
}

@Composable
private fun HomeworkDialogs(state: HomeworkState, vm: HomeworkViewModel) {
    val draft = state.draft
    if (draft != null) {
        key(draft.id) { HomeworkEditor(state, draft, vm) }
        return
    }
    val item = state.selected ?: return
    val data = item.payload
    val actions = rememberPlatformActions()
    val due = data.dueLabel()
    var deleting by rememberSaveable(item.id) { mutableStateOf(false) }
    VdvoemAlertDialog(
        onDismissRequest = vm::dismiss,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                SectionHeader(data.subject)
                InfoPill(stringResource(item.visibility()))
                data.lessonDate?.let { Text(stringResource(R.string.homework_lesson, Dates.format(it))) }
                Text(due, style = MaterialTheme.typography.titleSmall)
                if (data.text.isNotBlank()) Text(data.text, style = MaterialTheme.typography.bodyLarge)
                HomeworkPhotos(data.photos)
                if (item.shared && state.feed?.access?.connected == true) {
                    val partner = item.partnerStatus ?: HomeworkStatus.TODO
                    InfoPill(stringResource(R.string.homework_partner_status, stringResource(partner.label())))
                }
                StatusChoices(item.myStatus, !state.busy) { if (it != item.myStatus) vm.changeStatus(it) }
                state.error?.let { HomeworkError(it) }
                if (data.text.isNotBlank()) VdvoemTextButton(onClick = {
                    actions.shareText("${data.subject}\n${data.text}\n$due")
                }) { Text(stringResource(R.string.homework_send_text)) }
                if (item.mine) VdvoemTextButton(onClick = { deleting = true }, enabled = !state.busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.homework_delete))
                }
            }
        },
        dismissButton = { VdvoemTextButton(onClick = vm::dismiss) { Text(stringResource(R.string.homework_close)) } },
        confirmButton = {
            if (item.mine) VdvoemTextButton(onClick = vm::edit, enabled = !state.busy) {
                Text(stringResource(R.string.homework_edit))
            }
        }
    )
    if (deleting) VdvoemAlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.homework_confirm)) },
        text = { if (item.shared) Text(stringResource(R.string.homework_confirm_shared)) },
        dismissButton = { VdvoemTextButton(onClick = { deleting = false }) { Text(stringResource(R.string.timetable_cancel)) } },
        confirmButton = {
            VdvoemTextButton(onClick = { deleting = false; vm.delete() },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.homework_delete))
            }
        }
    )
}

private fun sampleHomework() = Homework("preview", HomeworkPayload("Геометрия", "§ 8, задачи 112–114",
    LocalDate(2026, 12, 14), 540, status = HomeworkStatus.IN_PROGRESS), mine = true, shared = true)

@Preview(showBackground = true)
@Composable
private fun HomeworkPreview() {
    VdvoemTheme {
        val state = HomeworkState(HomeworkFeed(PreferenceAccess("me"), listOf(sampleHomework())))
        HomeworkList(state, LocalDateTime(2026, 12, 13, 16, 30), Modifier, { _, _ -> }, {}, {})
    }
}

@Preview(showBackground = true)
@Composable
private fun LessonHomeworkPreview() {
    VdvoemTheme(darkTheme = true) {
        VdvoemCard { LessonActions(listOf(sampleHomework()), Modifier, {}, {}) }
    }
}
