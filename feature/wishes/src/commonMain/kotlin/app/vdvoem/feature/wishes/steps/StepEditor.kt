package app.vdvoem.feature.wishes.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.vdvoem.core.domain.model.WishStep
import app.vdvoem.core.domain.model.WishStepAssignee
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.components.VdvoemAlertDialog
import app.vdvoem.core.ui.components.VdvoemButton
import app.vdvoem.core.ui.components.VdvoemDatePickerDialog
import app.vdvoem.core.ui.components.VdvoemOutlinedButton
import app.vdvoem.core.ui.components.VdvoemRadioButton
import app.vdvoem.core.ui.components.VdvoemTextButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.wishes.resources.*
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StepEditor(step: WishStep, onDismiss: () -> Unit, onSave: (WishStep) -> Unit) {
    var title by rememberSaveable(step.id) { mutableStateOf(step.title) }
    var assignee by rememberSaveable(step.id) { mutableStateOf(step.assignee.name) }
    var dueAt by rememberSaveable(step.id) { mutableStateOf(step.dueAt) }
    var showDate by rememberSaveable(step.id) { mutableStateOf(false) }
    var error by rememberSaveable(step.id) { mutableStateOf(false) }
    val titleFocus = remember { FocusRequester() }
    VdvoemAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (step.id.isEmpty()) Res.string.steps_add else Res.string.steps_edit))
        },
        text = {
            val focus = LocalFocusManager.current
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        error = false
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(titleFocus),
                    label = { Text(stringResource(Res.string.wishes_field_title)) },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done
                    ),
                    maxLines = 4,
                    isError = error,
                    supportingText = if (error) {
                        { Text(stringResource(Res.string.steps_required)) }
                    } else null
                )
                Text(stringResource(Res.string.steps_assignee), style = MaterialTheme.typography.labelLarge)
                Column(Modifier.selectableGroup()) {
                    WishStepAssignee.entries.forEach { option ->
                        val selected = assignee == option.name
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = VdvoemSizes.minimumTouchTarget)
                                .selectable(selected, role = Role.RadioButton, onClick = { assignee = option.name }),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
                        ) {
                            VdvoemRadioButton(selected = selected, onClick = null)
                            Text(stringResource(option.label()), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                VdvoemOutlinedButton(
                    onClick = {
                        focus.clearFocus()
                        showDate = true
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(dueAt?.let { stepDueLabel(it) } ?: stringResource(Res.string.steps_set_due))
                }
                if (dueAt != null) {
                    VdvoemTextButton(onClick = { dueAt = null }) { Text(stringResource(Res.string.steps_clear_due)) }
                }
            }
        },
        confirmButton = {
            VdvoemButton(onClick = {
                if (title.isBlank()) {
                    error = true
                    titleFocus.requestFocus()
                } else {
                    onSave(step.copy(title = title.trim(), assignee = WishStepAssignee.valueOf(assignee), dueAt = dueAt))
                }
            }) { Text(stringResource(Res.string.wishes_save)) }
        },
        dismissButton = {
            VdvoemTextButton(onClick = onDismiss) { Text(stringResource(Res.string.wishes_cancel)) }
        }
    )
    if (showDate) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = dueAt?.let(Dates::toPickerMillis),
            initialDisplayMode = if (LocalDensity.current.fontScale > 1.3f) DisplayMode.Input else DisplayMode.Picker
        )
        VdvoemDatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                VdvoemTextButton(
                    enabled = picker.selectedDateMillis != null,
                    onClick = {
                        dueAt = picker.selectedDateMillis?.let(Dates::fromPickerMillis)
                        showDate = false
                    }
                ) { Text(stringResource(Res.string.wishes_save)) }
            },
            dismissButton = {
                VdvoemTextButton(onClick = { showDate = false }) { Text(stringResource(Res.string.wishes_cancel)) }
            }
        ) { DatePicker(state = picker) }
    }
}

@Preview(name = "Редактирование шага", widthDp = 360)
@Composable
private fun StepEditorPreview() {
    VdvoemTheme { StepEditor(WishStep("1", "Выбрать маршрут"), {}, {}) }
}
