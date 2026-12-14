package app.vdvoem.feature.mood

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.components.VdvoemAlertDialog
import app.vdvoem.core.ui.components.VdvoemButton
import app.vdvoem.core.ui.components.VdvoemTextButton
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.mood.resources.*
import app.vdvoem.feature.mood.resources.Res as R
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@Composable
internal fun MoodEditor(
    entry: MoodEntry,
    connected: Boolean,
    saving: Boolean,
    failed: Boolean,
    onSave: (Mood, String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var choice by rememberSaveable(entry.id) { mutableStateOf(entry.mood.name) }
    var comment by rememberSaveable(entry.id) { mutableStateOf(entry.comment) }
    var deleting by rememberSaveable(entry.id) { mutableStateOf(false) }
    val mood = Mood.valueOf(choice)
    val date = Dates.format(entry.date)
    val canSave = !entry.shared || mood != entry.mood || comment.trim() != entry.comment
    val tooLong = comment.length > COMMENT_LIMIT
    val cancel = { if (!saving) { if (deleting) deleting = false else onDismiss() } }

    VdvoemAlertDialog(
        onDismissRequest = cancel,
        title = { Text(if (deleting) stringResource(R.string.mood_confirm_title) else date) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
            ) {
                if (failed) {
                    Text(stringResource(R.string.mood_write_error), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                if (deleting) {
                    Text(stringResource(R.string.mood_confirm_message, date))
                } else {
                    Text(stringResource(moodVisibilityHint(entry, connected)), style = MaterialTheme.typography.bodyMedium)
                    MoodPicker(mood, !saving) { choice = it.name }
                    Text(stringResource(mood.label), style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = comment,
                        onValueChange = { comment = it },
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.mood_comment)) },
                        isError = tooLong,
                        maxLines = 4,
                        supportingText = {
                            Text(
                                if (tooLong) stringResource(R.string.mood_too_long, COMMENT_LIMIT)
                                else stringResource(R.string.mood_counter, comment.length, COMMENT_LIMIT)
                            )
                        }
                    )
                    VdvoemTextButton(enabled = !saving, onClick = { deleting = true }) {
                        Text(stringResource(R.string.mood_delete))
                    }
                }
            }
        },
        dismissButton = {
            VdvoemTextButton(enabled = !saving, onClick = cancel) { Text(stringResource(R.string.mood_cancel)) }
        },
        confirmButton = {
            VdvoemButton(
                enabled = !saving && (deleting || canSave && !tooLong),
                onClick = { if (deleting) onDelete() else onSave(mood, comment) }
            ) {
                val label = if (deleting) R.string.mood_delete else R.string.mood_save
                Text(stringResource(label))
            }
        }
    )
}

@Preview
@Composable
private fun MoodEditorPreview() {
    VdvoemTheme(darkTheme = true) {
        MoodEditor(
            MoodEntry("1", Dates.today(), Mood.GOOD, "", false, true, 1),
            connected = false, saving = false, failed = false, onSave = { _, _ -> }, onDelete = {}, onDismiss = {}
        )
    }
}
