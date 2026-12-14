package app.vdvoem.feature.voice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.feature.voice.audio.VoiceNotePlayer
import app.vdvoem.feature.voice.audio.VoiceNoteRecorder
import app.vdvoem.feature.voice.data.VoiceNote
import app.vdvoem.feature.voice.data.VoiceNotesRepository
import app.vdvoem.feature.voice.resources.*
import app.vdvoem.feature.voice.resources.Res as R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

data class VoiceUiState(
    val notes: List<VoiceNote> = emptyList(),
    val isRecording: Boolean = false,
    /** Секунды с начала текущей записи; тикают раз в секунду. */
    val elapsedSeconds: Int = 0,
    val playingId: String? = null,
    /** Заметка, ожидающая подтверждения удаления. */
    val pendingDelete: VoiceNote? = null,
    /** Строковый ресурс с сообщением об ошибке. */
    val errorRes: StringResource? = null
) {
    val isEmpty: Boolean
        get() = notes.isEmpty()
}

class VoiceViewModel(
    private val store: VoiceNotesRepository,
    private val recorder: VoiceNoteRecorder,
    private val player: VoiceNotePlayer,
    private val now: () -> Long = ::currentTimeMillis,
    private val newId: () -> String = ::randomUuid
) : ViewModel() {

    private val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private var ticker: Job? = null

    init {
        viewModelScope.launch {
            try {
                store.notes.collect { notes ->
                    _state.value = _state.value.copy(notes = notes)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.value = _state.value.copy(errorRes = R.string.voice_error_load)
            }
        }
    }

    /** Стартует запись. Разрешение запрашивает экран до вызова. */
    fun startRecording() {
        if (_state.value.isRecording) return
        player.stop()
        _state.value = _state.value.copy(playingId = null)
        if (recorder.start().isFailure) {
            _state.value = _state.value.copy(errorRes = R.string.voice_error_record)
            return
        }
        _state.value = _state.value.copy(
            isRecording = true,
            elapsedSeconds = 0,
            playingId = null,
            errorRes = null
        )
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (isActive && _state.value.isRecording) {
                delay(1_000L)
                _state.value = _state.value.copy(
                    elapsedSeconds = _state.value.elapsedSeconds + 1
                )
            }
        }
    }

    /** Останавливает запись и сохраняет заметку. */
    fun stopRecording() {
        if (!_state.value.isRecording) return
        ticker?.cancel()
        ticker = null
        val recordingResult = recorder.stop()
        val recording = recordingResult.getOrNull()
        val elapsed = _state.value.elapsedSeconds
        _state.value = _state.value.copy(isRecording = false, elapsedSeconds = 0)
        if (recording == null || recordingResult.isFailure) {
            _state.value = _state.value.copy(errorRes = R.string.voice_error_record)
            return
        }
        val note = VoiceNote(
            id = newId(),
            title = "",
            filePath = recording.filePath,
            durationMs = if (recording.durationMs > 0L) recording.durationMs else elapsed.toLong() * 1_000L,
            createdAt = now()
        )
        // Передаём файл хранилищу до первой возможной отмены при закрытии экрана.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                store.save(note)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.value = _state.value.copy(errorRes = R.string.voice_error_save)
            }
        }
    }

    /** Проигрывает заметку или останавливает текущее проигрывание. */
    fun togglePlay(note: VoiceNote) {
        if (_state.value.isRecording) return
        if (_state.value.playingId == note.id) {
            player.stop()
            _state.value = _state.value.copy(playingId = null)
            return
        }
        player.stop()
        _state.value = _state.value.copy(playingId = note.id, errorRes = null)
        val started = player.play(note.filePath) { result ->
            if (_state.value.playingId == note.id) {
                _state.value = _state.value.copy(
                    playingId = null,
                    errorRes = if (result.isFailure) R.string.voice_error_play else null
                )
            }
        }
        if (started.isFailure) {
            _state.value = _state.value.copy(playingId = null, errorRes = R.string.voice_error_play)
        }
    }

    fun requestDelete(note: VoiceNote) {
        _state.value = _state.value.copy(pendingDelete = note)
    }

    fun cancelDelete() {
        _state.value = _state.value.copy(pendingDelete = null)
    }

    fun confirmDelete() {
        val note = _state.value.pendingDelete ?: return
        if (_state.value.playingId == note.id) {
            player.stop()
            _state.value = _state.value.copy(playingId = null)
        }
        _state.value = _state.value.copy(pendingDelete = null)
        viewModelScope.launch {
            try {
                store.delete(note)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.value = _state.value.copy(errorRes = R.string.voice_error_delete)
            }
        }
    }

    fun microphonePermissionDenied() {
        _state.value = _state.value.copy(errorRes = R.string.voice_permission_message)
    }

    fun dismissError() {
        _state.value = _state.value.copy(errorRes = null)
    }

    override fun onCleared() {
        ticker?.cancel()
        if (recorder.isRecording) recorder.cancel()
        player.release()
        super.onCleared()
    }
}
