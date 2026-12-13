@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.vdvoem.feature.timetable.preparation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.components.VdvoemAlertDialog
import app.vdvoem.core.ui.components.VdvoemDatePickerDialog
import app.vdvoem.core.ui.components.VdvoemDropdownMenu
import app.vdvoem.core.ui.components.VdvoemFilterChip
import app.vdvoem.core.ui.components.VdvoemTextButton
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.feature.timetable.resources.*
import app.vdvoem.feature.timetable.resources.Res as R
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

internal fun PreparationError.label() = when (this) {
    PreparationError.SAVE -> R.string.prep_save_error
    PreparationError.CHANGED -> R.string.prep_changed
    PreparationError.REMOVED -> R.string.prep_removed
}

private fun PreparationDraft.titleLabel() = when (this) {
    is PreparationDraft.Plan -> if (version == null) R.string.prep_add_plan else R.string.prep_edit_plan
    is PreparationDraft.Topic -> if (version == null) R.string.prep_add_topic else R.string.prep_edit_topic
    is PreparationDraft.Comment -> if (version == null) R.string.prep_add_comment else R.string.prep_edit_comment
}

private fun PreparationDraft.invalidField(): StringResource? = when (this) {
    is PreparationDraft.Comment -> R.string.prep_enter_comment.takeIf { text.isBlank() }
    is PreparationDraft.Plan -> when {
        title.isBlank() -> R.string.prep_enter_title
        exam && subject.isBlank() -> R.string.prep_enter_subject
        else -> linksError(links)
    }
    is PreparationDraft.Topic -> if (title.isBlank()) R.string.prep_enter_topic else linksError(links)
}

private fun linksError(links: String) = R.string.prep_invalid_link.takeIf {
    preparationLinks(links).any { !validPreparationLink(it) }
}

@Composable
internal fun PreparationEditor(
    draft: PreparationDraft,
    subjects: List<String>,
    saving: Boolean,
    error: PreparationError?,
    act: (PreparationAction) -> Unit
) {
    var validating by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val invalid = if (validating) draft.invalidField() else null
    val dismiss = { act(PreparationAction.Edit(null)) }
    val update = { value: PreparationDraft -> act(PreparationAction.Edit(value)) }
    VdvoemAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(draft.titleLabel())) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                when (draft) {
                    is PreparationDraft.Plan -> PlanFields(draft, subjects, invalid, update)
                    is PreparationDraft.Topic -> {
                        DraftField(draft.title, R.string.prep_topic_title, invalid == R.string.prep_enter_topic) {
                            update(draft.copy(title = it))
                        }
                        Text(stringResource(R.string.prep_assign), style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                            Assignment.entries.forEach { choice ->
                                VdvoemFilterChip(selected = draft.assignment == choice,
                                    onClick = { update(draft.copy(assignment = choice)) },
                                    label = { Text(stringResource(choice.label())) })
                            }
                        }
                        LinksField(draft.links, invalid) { update(draft.copy(links = it)) }
                    }
                    is PreparationDraft.Comment -> DraftField(draft.text, R.string.prep_comment,
                        invalid == R.string.prep_enter_comment, multiLine = true) { update(draft.copy(text = it)) }
                }
                if (draft.version != null) {
                    VdvoemTextButton(onClick = { deleting = true }, enabled = !saving,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Text(stringResource(R.string.prep_delete))
                    }
                }
            }
        },
        dismissButton = { VdvoemTextButton(onClick = dismiss, enabled = !saving) { Text(stringResource(R.string.prep_cancel)) } },
        confirmButton = {
            Column {
                (invalid ?: error?.label())?.let {
                    Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium, color = adaptiveContentColor(MaterialTheme.colorScheme.error))
                }
                VdvoemTextButton(onClick = {
                    validating = true
                    if (draft.invalidField() == null) act(PreparationAction.Save)
                }, enabled = !saving) {
                    Text(stringResource(if (saving) R.string.prep_saving else R.string.prep_save))
                }
            }
        }
    )
    if (deleting) {
        val message = when (draft) {
            is PreparationDraft.Plan -> R.string.prep_delete_plan
            is PreparationDraft.Topic -> R.string.prep_delete_topic
            is PreparationDraft.Comment -> R.string.prep_delete_comment
        }
        PreparationConfirm(R.string.prep_delete, message, { deleting = false }) {
            deleting = false
            act(PreparationAction.Delete)
        }
    }
}

@Composable
private fun PlanFields(
    draft: PreparationDraft.Plan, subjects: List<String>, invalid: StringResource?, update: (PreparationDraft) -> Unit
) {
    var chooseSubject by rememberSaveable { mutableStateOf(false) }
    var chooseDate by rememberSaveable { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        VdvoemFilterChip(selected = draft.exam, onClick = { update(draft.copy(exam = true)) },
            label = { Text(stringResource(R.string.prep_exam)) })
        VdvoemFilterChip(selected = !draft.exam, onClick = { update(draft.copy(exam = false)) },
            label = { Text(stringResource(R.string.prep_event)) })
    }
    DraftField(draft.title, R.string.prep_title, invalid == R.string.prep_enter_title) { update(draft.copy(title = it)) }
    DraftField(draft.subject, if (draft.exam) R.string.prep_subject else R.string.prep_subject_optional,
        invalid == R.string.prep_enter_subject) { update(draft.copy(subject = it)) }
    if (subjects.isNotEmpty()) Box {
        VdvoemTextButton(onClick = { chooseSubject = true }) { Text(stringResource(R.string.prep_choose_subject)) }
        VdvoemDropdownMenu(expanded = chooseSubject, onDismissRequest = { chooseSubject = false }) {
            subjects.forEach { subject ->
                DropdownMenuItem(text = { Text(subject) }, onClick = {
                    chooseSubject = false
                    update(draft.copy(subject = subject))
                })
            }
        }
    }
    VdvoemTextButton(onClick = { chooseDate = true }) {
        Icon(Icons.Filled.DateRange, null)
        Text(stringResource(R.string.prep_date, Dates.format(draft.date)), Modifier.padding(start = VdvoemSpacing.xs))
    }
    LinksField(draft.links, invalid) { update(draft.copy(links = it)) }
    if (chooseDate) PreparationDatePicker(draft.date, { chooseDate = false }) {
        update(draft.copy(date = it))
        chooseDate = false
    }
}

@Composable
private fun DraftField(
    value: String, label: StringResource, invalid: Boolean, multiLine: Boolean = false, update: (String) -> Unit
) {
    OutlinedTextField(value = value, onValueChange = update, modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) }, singleLine = !multiLine, isError = invalid,
        minLines = if (multiLine) 2 else 1, maxLines = if (multiLine) 5 else 1)
}

@Composable
private fun LinksField(value: String, invalid: StringResource?, update: (String) -> Unit) {
    DraftField(value, R.string.prep_links, invalid == R.string.prep_invalid_link, multiLine = true, update = update)
    Text(stringResource(R.string.prep_links_hint), style = MaterialTheme.typography.bodySmall)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreparationDatePicker(date: LocalDate, cancel: () -> Unit, select: (LocalDate) -> Unit) {
    val inputMode = LocalDensity.current.fontScale > 1.3f
    val state = rememberDatePickerState(initialSelectedDateMillis = Dates.startOfDay(date),
        initialDisplayMode = if (inputMode) DisplayMode.Input else DisplayMode.Picker)
    VdvoemDatePickerDialog(
        modifier = Modifier.imePadding(), onDismissRequest = cancel,
        dismissButton = { VdvoemTextButton(onClick = cancel) { Text(stringResource(R.string.prep_cancel)) } },
        confirmButton = {
            VdvoemTextButton(enabled = state.selectedDateMillis != null, onClick = {
                state.selectedDateMillis?.let { select(Dates.toLocalDate(it)) }
            }) { Text(stringResource(R.string.prep_done)) }
        }
    ) { DatePicker(state = state) }
}

@Composable
internal fun PreparationConfirm(action: StringResource, message: StringResource, cancel: () -> Unit, confirm: () -> Unit) {
    VdvoemAlertDialog(onDismissRequest = cancel,
        text = { Text(stringResource(message), Modifier.verticalScroll(rememberScrollState())) },
        dismissButton = { VdvoemTextButton(onClick = cancel) { Text(stringResource(R.string.prep_cancel)) } },
        confirmButton = { VdvoemTextButton(onClick = confirm) { Text(stringResource(action)) } })
}

@Preview(showBackground = true)
@Composable
private fun PlanEditorPreview() = VdvoemTheme {
    PreparationEditor(PreparationDraft.Plan(id = "p", date = LocalDate(2027, 6, 3)), listOf("Физика"), false, null) {}
}

@Preview(showBackground = true)
@Composable
private fun TopicEditorPreview() {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
        VdvoemTheme(darkTheme = true) {
            PreparationEditor(PreparationDraft.Topic(id = "t"), emptyList(), false, null) {}
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CommentEditorPreview() = VdvoemTheme {
    PreparationEditor(PreparationDraft.Comment(id = "c"), emptyList(), false, null) {}
}
