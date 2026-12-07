package app.vdvoem.feature.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import app.vdvoem.core.ui.components.VdvoemAlertDialog as AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import app.vdvoem.core.ui.components.EmptyState
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemExtendedFloatingActionButton as ExtendedFloatingActionButton
import app.vdvoem.core.ui.components.VdvoemTextButton as TextButton
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.notes.data.Note
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Личные заметки: список, редактор и подтверждение удаления.
 *
 * Всё хранится только на этом устройстве — партнёр заметок не видит.
 */
@Composable
fun NotesScreen(
    state: NotesUiState,
    onAdd: () -> Unit,
    onEdit: (Note) -> Unit,
    onDismiss: () -> Unit,
    onUpdate: ((NoteDraft) -> NoteDraft) -> Unit,
    onSave: () -> Unit,
    onDeleteRequest: () -> Unit,
    onDeleteConfirm: () -> Unit,
    onDeleteCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = VdvoemSpacing.screenHorizontal,
                end = VdvoemSpacing.screenHorizontal,
                top = VdvoemSpacing.sm,
                bottom = VdvoemSpacing.listBottom
            ),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
        ) {
            if (state.isEmpty) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Filled.Edit,
                        title = stringResource(R.string.notes_empty_title),
                        message = stringResource(R.string.notes_empty_message)
                    )
                }
            } else {
                items(state.notes, key = { it.id }) { note ->
                    NoteCard(note = note, onClick = { onEdit(note) })
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = onAdd,
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = stringResource(R.string.notes_add),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(VdvoemSpacing.screenHorizontal)
                .padding(bottom = VdvoemSpacing.lg)
        )
    }

    state.draft?.let { draft ->
        NoteEditorDialog(
            draft = draft,
            onDismiss = onDismiss,
            onUpdate = onUpdate,
            onSave = onSave,
            onDeleteRequest = onDeleteRequest
        )
    }

    state.pendingDelete?.let {
        AlertDialog(
            onDismissRequest = onDeleteCancel,
            title = { Text(stringResource(R.string.notes_delete_confirm_title)) },
            text = { Text(stringResource(R.string.notes_delete_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = onDeleteConfirm,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(text = stringResource(R.string.notes_delete_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = onDeleteCancel) {
                    Text(stringResource(R.string.notes_cancel))
                }
            }
        )
    }
}

@Composable
private fun NoteCard(note: Note, onClick: () -> Unit) {
    VdvoemCard(onClick = onClick) {
        Text(
            text = note.title.ifBlank { stringResource(R.string.notes_untitled) },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (note.preview.isNotBlank()) {
            Text(
                text = note.preview,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = VdvoemSpacing.xs)
            )
        }
        Text(
            text = formatNoteDate(note.updatedAt),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = VdvoemSpacing.sm)
        )
    }
}

@Composable
private fun NoteEditorDialog(
    draft: NoteDraft,
    onDismiss: () -> Unit,
    onUpdate: ((NoteDraft) -> NoteDraft) -> Unit,
    onSave: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(if (draft.id == null) R.string.notes_new else R.string.notes_edit)
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
            ) {
                OutlinedTextField(
                    value = draft.title,
                    onValueChange = { value -> onUpdate { it.copy(title = value, error = null) } },
                    label = { Text(stringResource(R.string.notes_field_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = draft.body,
                    onValueChange = { value -> onUpdate { it.copy(body = value, error = null) } },
                    label = { Text(stringResource(R.string.notes_field_body)) },
                    isError = draft.error == R.string.notes_error_empty,
                    supportingText = if (draft.error == R.string.notes_error_empty) {
                        { Text(stringResource(R.string.notes_error_empty)) }
                    } else null,
                    minLines = 2,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                draft.error?.takeUnless { it == R.string.notes_error_empty }?.let { message ->
                    Text(
                        text = stringResource(message),
                        style = MaterialTheme.typography.bodySmall,
                        color = adaptiveContentColor(MaterialTheme.colorScheme.error)
                    )
                }
                if (draft.id != null) {
                    TextButton(
                        onClick = onDeleteRequest,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(text = stringResource(R.string.notes_delete))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave) {
                Text(stringResource(R.string.notes_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.notes_cancel))
            }
        }
    )
}

/** Дата в локальной зоне: «12 ноя, 18:40». */
private fun formatNoteDate(millis: Long): String =
    Instant.ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault())
        .format(DATE_FORMAT)

private val DATE_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())

@Preview(showBackground = true)
@Preview(name = "Заметки — шрифт 2×", showBackground = true, widthDp = 360, fontScale = 2f, locale = "ru")
@Preview(name = "Заметки — горизонтально", showBackground = true, widthDp = 740, heightDp = 360, locale = "ru")
@Composable
private fun NotesPreview() {
    VdvoemTheme {
        NotesScreen(
            state = NotesUiState(
                notes = listOf(
                    Note(
                        id = "1",
                        title = "Идеи для подарка",
                        body = "Тёплый свитер\nКнига про путешествия\nЧто-нибудь для кухни",
                        createdAt = 0L,
                        updatedAt = 0L
                    ),
                    Note(
                        id = "2",
                        title = "",
                        body = "Купить молоко и хлеб по дороге домой",
                        createdAt = 0L,
                        updatedAt = 0L
                    )
                )
            ),
            onAdd = {},
            onEdit = {},
            onDismiss = {},
            onUpdate = {},
            onSave = {},
            onDeleteRequest = {},
            onDeleteConfirm = {},
            onDeleteCancel = {}
        )
    }
}

@Preview(name = "Редактор заметки — шрифт 2×", showBackground = true, widthDp = 360, heightDp = 740, fontScale = 2f, locale = "ru")
@Composable
private fun NoteEditorPreview() {
    VdvoemTheme {
        NoteEditorDialog(
            draft = NoteDraft(error = R.string.notes_error_empty),
            onDismiss = {},
            onUpdate = {},
            onSave = {},
            onDeleteRequest = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun NotesEmptyPreview() {
    VdvoemTheme {
        NotesScreen(
            state = NotesUiState(),
            onAdd = {},
            onEdit = {},
            onDismiss = {},
            onUpdate = {},
            onSave = {},
            onDeleteRequest = {},
            onDeleteConfirm = {},
            onDeleteCancel = {}
        )
    }
}
