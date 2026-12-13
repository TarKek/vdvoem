@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.vdvoem.feature.timetable

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.components.*
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.timetable.resources.*
import app.vdvoem.feature.timetable.resources.Res as R
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@Composable
internal fun HomeworkEditor(state: HomeworkState, draft: HomeworkDraft, vm: HomeworkViewModel) {
    var processing by remember { mutableStateOf(false) }
    val data = draft.payload
    val pick = rememberHomeworkPhotoPicker(HOMEWORK_PHOTOS - data.photos.size) { photos, failed ->
        processing = false
        if (photos.isNotEmpty()) vm.update { it.copy(payload = it.payload.copy(photos = it.payload.photos + photos)) }
        if (failed) vm.photoError(R.string.homework_photo_error)
    }
    val subjects = remember(state.lessons, state.items) { state.subjects }
    VdvoemAlertDialog(
        onDismissRequest = vm::dismiss,
        text = {
            val focus = LocalFocusManager.current
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                SectionHeader(stringResource(if (draft.editing) R.string.homework_edit_title else R.string.homework_add))
                HomeworkFields(draft, subjects, !state.busy, vm::update)
                Text(stringResource(R.string.homework_photos, data.photos.size, HOMEWORK_PHOTOS),
                    style = MaterialTheme.typography.titleSmall)
                HomeworkPhotos(data.photos, remove = if (processing || state.busy) null else { index ->
                    vm.update { it.copy(payload = it.payload.copy(photos = it.payload.photos.filterIndexed { i, _ -> i != index })) }
                })
                if (processing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.homework_photo_loading))
                } else if (data.photos.size < HOMEWORK_PHOTOS) {
                    VdvoemOutlinedButton(onClick = {
                        focus.clearFocus()
                        processing = true
                        pick()
                    }, enabled = !state.busy) {
                        Text(stringResource(R.string.homework_add_photo))
                    }
                }
                StatusChoices(data.status, !state.busy) { status ->
                    vm.update { it.copy(payload = it.payload.copy(status = status)) }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = VdvoemSizes.touchTarget)
                    .toggleable(draft.shared, enabled = !state.busy, role = Role.Switch) { checked ->
                        vm.update { it.copy(shared = checked) }
                    }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                    Text(stringResource(R.string.homework_share), Modifier.weight(1f))
                    VdvoemSwitch(draft.shared, null, enabled = !state.busy)
                }
                if (draft.shared) Text(stringResource(if (state.feed?.access?.connected == true)
                    R.string.homework_share_hint else R.string.homework_share_future), style = MaterialTheme.typography.bodySmall)
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.error?.let { error ->
                    val requester = remember { BringIntoViewRequester() }
                    Box(Modifier.bringIntoViewRequester(requester)) { HomeworkError(error) }
                    LaunchedEffect(error) { requester.bringIntoView() }
                }
            }
        },
        dismissButton = {
            VdvoemTextButton(onClick = vm::dismiss, enabled = !state.busy) { Text(stringResource(R.string.timetable_cancel)) }
        },
        confirmButton = {
            VdvoemTextButton(onClick = vm::save, enabled = draft.canSave && !processing && !state.busy) {
                Text(stringResource(R.string.timetable_save))
            }
        }
    )
}

@Composable
private fun HomeworkFields(
    draft: HomeworkDraft,
    subjects: List<String>,
    enabled: Boolean,
    update: ((HomeworkDraft) -> HomeworkDraft) -> Unit
) {
    val data = draft.payload
    val focus = LocalFocusManager.current
    var calendar by rememberSaveable { mutableStateOf(false) }
    fun subject(name: String) = update { it.copy(payload = it.payload.copy(subject = name)) }
    if (data.lessonDate != null) {
        Text(data.subject, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.homework_lesson, Dates.format(data.lessonDate)))
    } else {
        if (subjects.isNotEmpty()) SubjectChooser(subjects, stringResource(R.string.homework_choose_subject), false) {
            it?.let(::subject)
        }
        val missing = data.subject.isBlank() && (data.text.isNotBlank() || data.photos.isNotEmpty())
        OutlinedTextField(data.subject, ::subject, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
            isError = missing, label = { Text(stringResource(R.string.timetable_subject)) },
            supportingText = if (missing) { { HomeworkError(R.string.timetable_error_subject) } } else null)
    }
    OutlinedTextField(data.text, { text -> update { it.copy(payload = it.payload.copy(text = text)) } },
        Modifier.fillMaxWidth(), enabled = enabled, minLines = 3,
        label = { Text(stringResource(R.string.homework_text)) },
        supportingText = { Text(stringResource(R.string.homework_text_hint)) })
    Text(stringResource(R.string.homework_due, Dates.format(data.dueDate)), style = MaterialTheme.typography.titleSmall)
    VdvoemOutlinedButton(onClick = { focus.clearFocus(); calendar = true }, enabled = enabled) {
        Text(stringResource(R.string.homework_change_date))
    }
    OutlinedTextField(draft.time, { time -> update { it.copy(time = time) } }, Modifier.fillMaxWidth(),
        enabled = enabled, singleLine = true, isError = draft.invalidTime,
        label = { Text(stringResource(R.string.homework_time)) },
        supportingText = {
            if (draft.invalidTime) HomeworkError(R.string.timetable_error_time)
            else Text(stringResource(R.string.homework_time_hint))
        })
    if (calendar) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = Dates.startOfDay(data.dueDate),
            initialDisplayMode = if (LocalDensity.current.fontScale > 1.3f) DisplayMode.Input else DisplayMode.Picker)
        VdvoemDatePickerDialog(
            onDismissRequest = { calendar = false },
            dismissButton = {
                VdvoemTextButton(onClick = { calendar = false }) { Text(stringResource(R.string.timetable_cancel)) }
            },
            confirmButton = {
                VdvoemTextButton(enabled = picker.selectedDateMillis != null, onClick = {
                    picker.selectedDateMillis?.let { millis ->
                        update { it.copy(payload = it.payload.copy(dueDate = Dates.toLocalDate(millis))) }
                    }
                    calendar = false
                }) { Text(stringResource(R.string.homework_ok)) }
            }
        ) { DatePicker(picker) }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeworkFieldsPreview() {
    VdvoemTheme {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            HomeworkFields(HomeworkDraft("preview", HomeworkPayload("", "", LocalDate(2026, 12, 15))),
                listOf("История"), true, {})
            StatusChoices(HomeworkStatus.TODO, true) {}
        }
    }
}
