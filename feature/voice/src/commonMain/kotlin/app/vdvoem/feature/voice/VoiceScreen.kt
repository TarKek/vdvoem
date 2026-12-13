package app.vdvoem.feature.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Close
import app.vdvoem.core.ui.components.VdvoemAlertDialog as AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import app.vdvoem.core.ui.components.EmptyState
import app.vdvoem.core.ui.components.InfoPill
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemExtendedFloatingActionButton as ExtendedFloatingActionButton
import app.vdvoem.core.ui.components.VdvoemFilledTonalIconButton as FilledTonalIconButton
import app.vdvoem.core.ui.components.VdvoemTextButton as TextButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.platform.rememberPlatformActions
import app.vdvoem.feature.voice.data.VoiceNote
import app.vdvoem.feature.voice.platform.formatVoiceNoteTime
import app.vdvoem.feature.voice.resources.*
import app.vdvoem.feature.voice.resources.Res as R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

/**
 * Экран голосовых заметок: список записей, проигрывание, запись и удаление.
 *
 * Разрешение на микрофон запрашивается через общий PlatformActions: запись
 * стартует только после подтверждения, отказ показывается локализованной ошибкой.
 */
@Composable
fun VoiceScreen(
    state: VoiceUiState,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onTogglePlay: (VoiceNote) -> Unit,
    onDeleteRequest: (VoiceNote) -> Unit,
    onDeleteConfirm: () -> Unit,
    onDeleteCancel: () -> Unit,
    onDismissError: () -> Unit,
    onMicrophonePermissionDenied: () -> Unit,
    modifier: Modifier = Modifier
) {
    val platformActions = rememberPlatformActions()
    val scope = rememberCoroutineScope()
    val requestingPermissionState = remember { mutableStateOf(false) }

    val startOrStop: () -> Unit = {
        if (state.isRecording) {
            onStopRecording()
        } else if (!requestingPermissionState.value) {
            requestingPermissionState.value = true
            scope.launch {
                try {
                    if (platformActions.requestMicrophonePermission()) {
                        onStartRecording()
                    } else {
                        onMicrophonePermissionDenied()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    onMicrophonePermissionDenied()
                } finally {
                    requestingPermissionState.value = false
                }
            }
        }
    }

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
                        icon = Icons.Filled.PlayArrow,
                        title = stringResource(R.string.voice_empty_title),
                        message = stringResource(R.string.voice_empty_message)
                    )
                }
            } else {
                itemsIndexed(state.notes, key = { _, note -> note.id }) { index, note ->
                    VoiceNoteCard(
                        note = note,
                        index = index,
                        isPlaying = state.playingId == note.id,
                        playbackEnabled = !state.isRecording,
                        onToggle = { onTogglePlay(note) },
                        onDelete = { onDeleteRequest(note) }
                    )
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = startOrStop,
            icon = {
                Icon(
                    imageVector = if (state.isRecording) Icons.Filled.Close else Icons.Filled.PlayArrow,
                    contentDescription = null
                )
            },
            text = if (state.isRecording) {
                stringResource(R.string.voice_stop_with_time, formatDuration(state.elapsedSeconds))
            } else {
                stringResource(R.string.voice_record)
            },
            containerColor = if (state.isRecording) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
            contentColor = if (state.isRecording) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(VdvoemSpacing.screenHorizontal)
                .padding(bottom = VdvoemSpacing.lg)
        )
    }

    state.pendingDelete?.let {
        AlertDialog(
            onDismissRequest = onDeleteCancel,
            title = { Text(stringResource(R.string.voice_delete_confirm_title)) },
            text = { Text(stringResource(R.string.voice_delete_confirm_message)) },
            confirmButton = {
                TextButton(onClick = onDeleteConfirm) {
                    Text(
                        text = stringResource(R.string.voice_delete_confirm_action),
                        color = adaptiveContentColor(MaterialTheme.colorScheme.error)
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDeleteCancel) {
                    Text(stringResource(R.string.voice_cancel))
                }
            }
        )
    }

    state.errorRes?.let { message ->
        AlertDialog(
            onDismissRequest = onDismissError,
            title = {
                Text(stringResource(
                    if (message == R.string.voice_permission_message) R.string.voice_permission_title
                    else R.string.voice_error_title
                ))
            },
            text = { Text(stringResource(message)) },
            confirmButton = {
                TextButton(onClick = onDismissError) {
                    Text(stringResource(R.string.voice_ok))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceNoteCard(
    note: VoiceNote,
    index: Int,
    isPlaying: Boolean,
    playbackEnabled: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit
) {
    VdvoemCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalIconButton(onClick = onToggle, enabled = playbackEnabled) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Close else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.voice_stop else R.string.voice_play
                    )
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = VdvoemSpacing.sm)
            ) {
                Text(
                    text = note.title.ifBlank { stringResource(R.string.voice_note_title, index + 1) },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    modifier = Modifier.padding(top = VdvoemSpacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
                ) {
                    Text(
                        text = formatVoiceNoteTime(note.createdAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    InfoPill(text = formatDuration(note.durationSeconds))
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.voice_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(VdvoemSizes.iconMd)
                )
            }
        }
    }
}

@Preview
@Composable
private fun VoiceScreenPreview() {
    VdvoemTheme {
        VoiceScreen(
            state = VoiceUiState(
                notes = listOf(
                    VoiceNote(
                        id = "1",
                        title = "",
                        filePath = "",
                        durationMs = 42_000L,
                        createdAt = 0L
                    ),
                    VoiceNote(
                        id = "2",
                        title = "",
                        filePath = "",
                        durationMs = 7_500L,
                        createdAt = 0L
                    )
                )
            ),
            onStartRecording = {},
            onStopRecording = {},
            onTogglePlay = {},
            onDeleteRequest = {},
            onDeleteConfirm = {},
            onDeleteCancel = {},
            onDismissError = {},
            onMicrophonePermissionDenied = {}
        )
    }
}
