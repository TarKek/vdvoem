package app.vdvoem.feature.cycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import app.vdvoem.core.ui.components.VdvoemAlertDialog as AlertDialog
import app.vdvoem.core.ui.components.VdvoemButton as Button
import app.vdvoem.core.ui.components.VdvoemModalBottomSheet as ModalBottomSheet
import app.vdvoem.core.ui.components.VdvoemSwitch as Switch
import app.vdvoem.core.ui.components.VdvoemTextButton as TextButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.feature.cycle.resources.*
import app.vdvoem.feature.cycle.resources.Res as R
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

private val isoDatePattern = Regex("\\d{4}-\\d{2}-\\d{2}")

private fun parsePeriodDate(value: String): LocalDate? =
    value.trim().let { date ->
        if (isoDatePattern.matches(date)) runCatching { LocalDate.parse(date) }.getOrNull() else null
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CyclePeriodEditor(
    draft: CyclePeriodDraft,
    today: LocalDate,
    canDelete: Boolean,
    error: StringResource?,
    onDismiss: () -> Unit,
    onUpdate: ((CyclePeriodDraft) -> CyclePeriodDraft) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit
) {
    var attemptedSave by rememberSaveable(draft.id) { mutableStateOf(false) }
    var confirmDelete by rememberSaveable(draft.id) { mutableStateOf(false) }
    val start = parsePeriodDate(draft.start)
    val end = parsePeriodDate(draft.endInclusive)
    val showDateErrors = attemptedSave || error == R.string.cycle_error_dates
    val startError = when {
        showDateErrors && start == null -> R.string.cycle_error_dates
        error == R.string.cycle_error_future && start != null && start > today -> R.string.cycle_error_future
        error == R.string.cycle_error_overlap -> R.string.cycle_error_overlap
        else -> null
    }
    val endError = when {
        showDateErrors && (end == null || (start != null && end < start)) -> R.string.cycle_error_dates
        error == R.string.cycle_error_future && end != null && end > today -> R.string.cycle_error_future
        error == R.string.cycle_error_overlap -> R.string.cycle_error_overlap
        else -> null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VdvoemSpacing.screenHorizontal)
                .padding(bottom = VdvoemSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
        ) {
            Text(
                text = stringResource(
                    if (canDelete) R.string.cycle_period_edit else R.string.cycle_period_add
                ),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.cycle_period_local_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = draft.start,
                onValueChange = { value -> onUpdate { it.copy(start = value) } },
                label = { Text(stringResource(R.string.cycle_period_start_label)) },
                supportingText = {
                    Text(
                        stringResource(startError ?: R.string.cycle_date_format)
                    )
                },
                isError = startError != null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget))
                    .toggleable(
                        value = draft.ongoing,
                        role = Role.Switch,
                        onValueChange = { checked -> onUpdate { it.copy(ongoing = checked) } }
                    ),
                horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
                ) {
                    Text(
                        text = stringResource(R.string.cycle_period_ongoing),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = stringResource(R.string.cycle_period_ongoing_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = draft.ongoing, onCheckedChange = null)
            }
            if (!draft.ongoing) {
                OutlinedTextField(
                    value = draft.endInclusive,
                    onValueChange = { value -> onUpdate { it.copy(endInclusive = value) } },
                    label = { Text(stringResource(R.string.cycle_period_end_label)) },
                    supportingText = {
                        Text(
                            stringResource(endError ?: R.string.cycle_date_format)
                        )
                    },
                    isError = endError != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            error?.let { message ->
                Text(
                    text = stringResource(message),
                    style = MaterialTheme.typography.bodySmall,
                    color = adaptiveContentColor(MaterialTheme.colorScheme.error)
                )
            }
            Button(
                onClick = {
                    attemptedSave = true
                    onSave()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.cycle_sheet_save))
            }
            if (canDelete) {
                TextButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = adaptiveContentColor(MaterialTheme.colorScheme.error)
                    )
                ) {
                    Text(stringResource(R.string.cycle_period_delete))
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.cycle_sheet_cancel))
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.cycle_period_delete_title)) },
            text = { Text(stringResource(R.string.cycle_period_delete_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = adaptiveContentColor(MaterialTheme.colorScheme.error)
                    )
                ) {
                    Text(stringResource(R.string.cycle_period_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.cycle_sheet_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CycleSettingsEditor(
    draft: CycleSettingsDraft,
    error: StringResource?,
    onDismiss: () -> Unit,
    onUpdate: ((CycleSettingsDraft) -> CycleSettingsDraft) -> Unit,
    onSave: () -> Unit
) {
    var attemptedSave by rememberSaveable { mutableStateOf(false) }
    val showValidation = attemptedSave || error == R.string.cycle_error_dates
    val cycleInvalid = showValidation && draft.cycleLength.isNotBlank() &&
        (draft.cycleLength.toIntOrNull()?.let { it <= 0 } != false)
    val periodInvalid = showValidation && draft.periodLength.isNotBlank() &&
        (draft.periodLength.toIntOrNull()?.let { it <= 0 } != false)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VdvoemSpacing.screenHorizontal)
                .padding(bottom = VdvoemSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
        ) {
            Text(
                text = stringResource(R.string.cycle_settings_title),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.cycle_settings_meaning),
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedTextField(
                value = draft.cycleLength,
                onValueChange = { value -> onUpdate { it.copy(cycleLength = value) } },
                label = { Text(stringResource(R.string.cycle_settings_cycle_length)) },
                supportingText = {
                    Text(
                        stringResource(
                            if (cycleInvalid) R.string.cycle_settings_positive else R.string.cycle_settings_cycle_hint
                        )
                    )
                },
                isError = cycleInvalid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = draft.periodLength,
                onValueChange = { value -> onUpdate { it.copy(periodLength = value) } },
                label = { Text(stringResource(R.string.cycle_settings_period_length)) },
                supportingText = {
                    Text(
                        stringResource(
                            if (periodInvalid) R.string.cycle_settings_positive else R.string.cycle_settings_period_hint
                        )
                    )
                },
                isError = periodInvalid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = stringResource(R.string.cycle_settings_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            error?.let { message ->
                Text(
                    text = stringResource(
                        if (message == R.string.cycle_error_dates) R.string.cycle_settings_positive else message
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = adaptiveContentColor(MaterialTheme.colorScheme.error)
                )
            }
            Button(
                onClick = {
                    attemptedSave = true
                    onSave()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.cycle_sheet_save))
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.cycle_sheet_cancel))
            }
        }
    }
}

@Preview
@Composable
private fun CyclePeriodEditorPreview() {
    VdvoemTheme {
        CyclePeriodEditor(
            draft = CyclePeriodDraft(
                id = "preview",
                start = "2026-12-01",
                endInclusive = "2026-12-04",
                ongoing = false
            ),
            today = LocalDate(2026, 12, 12),
            canDelete = true,
            error = null,
            onDismiss = {},
            onUpdate = {},
            onSave = {},
            onDelete = {}
        )
    }
}

@Preview
@Composable
private fun CycleSettingsEditorPreview() {
    VdvoemTheme {
        CycleSettingsEditor(
            draft = CycleSettingsDraft(cycleLength = "", periodLength = ""),
            error = null,
            onDismiss = {},
            onUpdate = {},
            onSave = {}
        )
    }
}
