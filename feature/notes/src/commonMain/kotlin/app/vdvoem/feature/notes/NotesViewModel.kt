package app.vdvoem.feature.notes

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.feature.notes.resources.*
import app.vdvoem.feature.notes.resources.Res as R
import org.jetbrains.compose.resources.StringResource
import app.vdvoem.feature.notes.data.Note
import app.vdvoem.feature.notes.data.NotesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** Черновик заметки в редакторе: null — редактор закрыт. */
data class NoteDraft(
    val id: String? = null,
    val title: String = "",
    val body: String = "",
    val error: StringResource? = null
)

data class NotesUiState(
    val notes: List<Note> = emptyList(),
    val draft: NoteDraft? = null,
    /** Заметка, ожидающая подтверждения удаления. */
    val pendingDelete: Note? = null
) {
    val isEmpty: Boolean
        get() = notes.isEmpty()
}

class NotesViewModel(
    private val repository: NotesRepository,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val draft = MutableStateFlow(restoreDraft())
    private var revision = 0L
    private var savingRevision: Long? = null
    private val pendingDelete = MutableStateFlow<Note?>(null)
    private val _state = MutableStateFlow(NotesUiState(draft = draft.value))
    private var loadedNotes: List<Note>? = null

    val state: StateFlow<NotesUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val notes = repository.observeAll().onEach { loadedNotes = it }
            combine(notes, draft, pendingDelete) { items, editing, deleting ->
                NotesUiState(notes = items, draft = editing, pendingDelete = deleting)
            }.collect { _state.value = it }
        }
    }

    fun addNote() {
        setDraft(NoteDraft())
    }

    fun edit(note: Note) {
        setDraft(NoteDraft(id = note.id, title = note.title, body = note.body))
    }

    fun update(transform: (NoteDraft) -> NoteDraft) {
        setDraft(draft.value?.let(transform))
    }

    fun dismiss() {
        setDraft(null)
    }

    fun save() {
        val current = draft.value ?: return
        val version = revision
        if (savingRevision == version) return
        val title = current.title.trim()
        val body = current.body.trim()
        if (title.isEmpty() && body.isEmpty()) {
            setDraft(current.copy(error = R.string.notes_error_empty))
            return
        }
        if (current.id != null && loadedNotes == null) {
            setDraft(current.copy(error = R.string.notes_error_loading))
            return
        }
        val existing = current.id?.let { id -> loadedNotes?.firstOrNull { it.id == id } }
        if (current.id != null && existing == null) {
            setDraft(current.copy(error = R.string.notes_error_missing))
            return
        }
        val now = currentTimeMillis()
        val note = Note(
            id = current.id ?: randomUuid(),
            title = title,
            body = body,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        savingRevision = version
        viewModelScope.launch {
            try {
                repository.save(note)
                if (revision == version) setDraft(null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (revision == version) setDraft(current.copy(error = R.string.notes_error_save))
            } finally {
                if (savingRevision == version) savingRevision = null
            }
        }
    }

    /** Удаление всегда через подтверждение: заметки личные, восстановить их неоткуда. */
    fun requestDelete() {
        val current = draft.value ?: return
        val id = current.id ?: return
        val note = state.value.notes.firstOrNull { it.id == id } ?: return
        pendingDelete.value = note
    }

    fun cancelDelete() {
        pendingDelete.value = null
    }

    fun confirmDelete() {
        val note = pendingDelete.value ?: return
        val version = revision
        pendingDelete.value = null
        viewModelScope.launch {
            try {
                repository.delete(note.id)
                if (revision == version && draft.value?.id == note.id) setDraft(null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (revision == version && draft.value?.id == note.id) {
                    setDraft(draft.value?.copy(error = R.string.notes_error_save))
                }
            }
        }
    }

    private fun restoreDraft(): NoteDraft? {
        if (savedStateHandle.get<Boolean>("note.draft.open") != true) return null
        return NoteDraft(
            id = savedStateHandle["note.draft.id"],
            title = savedStateHandle["note.draft.title"] ?: "",
            body = savedStateHandle["note.draft.body"] ?: "",
            error = when (savedStateHandle.get<String>("note.draft.error")) {
                "empty" -> R.string.notes_error_empty
                "loading" -> R.string.notes_error_loading
                "missing" -> R.string.notes_error_missing
                "save" -> R.string.notes_error_save
                else -> null
            }
        )
    }

    private fun setDraft(value: NoteDraft?) {
        revision++
        if (value == null) {
            savedStateHandle.keys().filter { it.startsWith("note.draft.") }
                .forEach { savedStateHandle.remove<Any?>(it) }
        } else {
            savedStateHandle["note.draft.open"] = true
            savedStateHandle["note.draft.id"] = value.id
            savedStateHandle["note.draft.title"] = value.title
            savedStateHandle["note.draft.body"] = value.body
            savedStateHandle["note.draft.error"] = when (value.error) {
                R.string.notes_error_empty -> "empty"
                R.string.notes_error_loading -> "loading"
                R.string.notes_error_missing -> "missing"
                R.string.notes_error_save -> "save"
                else -> null
            }
        }
        draft.value = value
        _state.value = _state.value.copy(draft = value)
    }
}
