package app.vdvoem.feature.dates

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import app.vdvoem.core.ui.components.VdvoemButton
import app.vdvoem.core.ui.components.VdvoemModalBottomSheet
import app.vdvoem.core.ui.components.VdvoemTextButton
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.feature.dates.resources.*
import app.vdvoem.feature.dates.resources.Res as R
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateEditorSheet(editor: DateEditor, state: DatesUiState, onAction: (DatesAction) -> Unit) {
    VdvoemModalBottomSheet(
        onDismissRequest = { onAction(DatesAction.Cancel) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        DateForm(editor.original, state, onAction)
    }
}

@Composable
private fun DateForm(original: SharedDate?, state: DatesUiState, onAction: (DatesAction) -> Unit) {
    val initial = original?.details ?: DateDetails("")
    var title by rememberSaveable { mutableStateOf(initial.title) }
    var description by rememberSaveable { mutableStateOf(initial.description) }
    var link by rememberSaveable { mutableStateOf(initial.link) }
    var cost by rememberSaveable { mutableStateOf(initial.costRub?.toString().orEmpty()) }
    var duration by rememberSaveable { mutableStateOf(initial.durationMinutes?.toString().orEmpty()) }
    var place by rememberSaveable { mutableStateOf(initial.place) }
    var categoryName by rememberSaveable { mutableStateOf(initial.category.name) }
    var atHome by rememberSaveable { mutableStateOf(initial.atHome) }
    var note by rememberSaveable { mutableStateOf(initial.note) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val titleFocus = remember { FocusRequester() }
    val linkFocus = remember { FocusRequester() }
    val costFocus = remember { FocusRequester() }
    val durationFocus = remember { FocusRequester() }
    val invalidLink = !validDateLink(link.trim())
    val invalidCost = cost.isNotBlank() && (cost.trim().toIntOrNull() ?: -1) < 0
    val invalidDuration = duration.isNotBlank() && (duration.trim().toIntOrNull() ?: 0) <= 0
    val stale = original != null && original !in state.collection?.dates.orEmpty()
    Column(
        modifier = Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = VdvoemSpacing.screenHorizontal).padding(bottom = VdvoemSpacing.xxl),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        Text(
            stringResource(if (original == null) R.string.dates_add else R.string.dates_edit_title),
            style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() }
        )
        Text(
            stringResource(if (state.collection?.access?.connected == true) R.string.dates_shared else R.string.dates_will_share),
            style = MaterialTheme.typography.bodyMedium
        )
        DateField(R.string.dates_name, title, { title = it }, Modifier.focusRequester(titleFocus),
            error = R.string.dates_invalid_name.takeIf { submitted && title.isBlank() })
        DateField(R.string.dates_description, description, { description = it }, multiline = true)
        DateField(R.string.dates_link, link, { link = it }, Modifier.focusRequester(linkFocus),
            keyboard = KeyboardType.Uri, error = R.string.dates_invalid_link.takeIf { submitted && invalidLink })
        DateField(R.string.dates_cost, cost, { cost = it }, Modifier.focusRequester(costFocus),
            keyboard = KeyboardType.Number, error = R.string.dates_invalid_cost.takeIf { submitted && invalidCost })
        DateField(R.string.dates_duration, duration, { duration = it }, Modifier.focusRequester(durationFocus),
            keyboard = KeyboardType.Number, error = R.string.dates_invalid_duration.takeIf { submitted && invalidDuration })
        DateField(R.string.dates_place, place, { place = it })
        DateOptions(
            DateCategory.valueOf(categoryName), atHome, allowAny = false,
            onCategory = { if (it != null) categoryName = it.name },
            onHome = { if (it != null) atHome = it }
        )
        DateField(R.string.dates_note, note, { note = it }, multiline = true)
        if (stale || state.writeFailed || state.loadFailed) {
            val message = when {
                stale -> R.string.dates_stale
                state.loadFailed -> R.string.dates_load_error
                else -> R.string.dates_write_error
            }
            Text(stringResource(message), color = adaptiveContentColor(MaterialTheme.colorScheme.error))
            if (state.loadFailed) {
                VdvoemTextButton(onClick = { onAction(DatesAction.Retry) }) { Text(stringResource(R.string.dates_retry)) }
            }
        }
        VdvoemButton(
            modifier = Modifier.fillMaxWidth(), enabled = state.canWrite && !stale,
            onClick = {
                submitted = true
                when {
                    title.isBlank() -> titleFocus.requestFocus()
                    invalidLink -> linkFocus.requestFocus()
                    invalidCost -> costFocus.requestFocus()
                    invalidDuration -> durationFocus.requestFocus()
                    else -> {
                        focusManager.clearFocus()
                        onAction(DatesAction.Save(DateDetails(
                            title = title.trim(), description = description.trim(), link = link.trim(),
                            costRub = cost.trim().toIntOrNull(), durationMinutes = duration.trim().toIntOrNull(),
                            place = place.trim(), category = DateCategory.valueOf(categoryName),
                            atHome = atHome, note = note.trim()
                        )))
                    }
                }
            }
        ) { Text(stringResource(if (state.busy) R.string.dates_saving else R.string.dates_save)) }
        VdvoemTextButton(
            onClick = { onAction(DatesAction.Cancel) }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy
        ) { Text(stringResource(R.string.dates_cancel)) }
    }
}

@Composable
private fun DateField(
    label: StringResource, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    multiline: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, error: StringResource? = null
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) }, singleLine = !multiline,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (multiline) ImeAction.Default else ImeAction.Next),
        isError = error != null,
        supportingText = if (error == null) null else { { Text(stringResource(error)) } }
    )
}

@Preview(name = "Новая идея", showBackground = true, locale = "ru")
@Composable
private fun DateFormPreview() {
    VdvoemTheme { DateForm(null, DatesUiState(), {}) }
}
