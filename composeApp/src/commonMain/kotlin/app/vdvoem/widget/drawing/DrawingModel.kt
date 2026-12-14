package app.vdvoem.widget.drawing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class Result { Queued, SendFailed, HideFailed }

internal data class Editor(
    val access: PreferenceAccess? = null,
    val drawing: Drawing = Drawing(),
    val undo: Boolean = false,
    val redo: Boolean = false,
    val incoming: Drawing? = null,
    val hidden: Boolean = false,
    val invalid: Boolean = false,
    val loadFailed: Boolean = false,
    val draftFailed: Boolean = false,
    val saving: Boolean = false,
    val busy: Boolean = false,
    val result: Result? = null
) {
    val connected get() = access?.connected == true && access.pairId.isNotBlank() && access.ownerDeviceId.isNotBlank()
}

internal class DrawingModel(private val repository: PairEntryRepository) : ViewModel() {
    var state by mutableStateOf(Editor())
        private set
    private val past = ArrayDeque<Drawing>()
    private val future = ArrayDeque<Drawing>()
    private var draftId = ""
    private var sentId = ""
    private var hiddenId = ""
    private var token: String? = null
    private var observation: Job? = null
    private val writes = Mutex()
    private var revision = 0L
    private var session = 0L

    init { observe() }

    fun observe() {
        observation?.cancel()
        state = state.copy(loadFailed = false)
        observation = viewModelScope.launch {
            try {
                repository.observe("drawing", "drawingDraft", "drawingHidden").collect { accept(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state.copy(loadFailed = true)
            }
        }
    }

    private fun accept(feed: PairFeed) {
        val access = feed.access
        if (state.access != access) {
            session++
            val draft = feed.local("drawingDraft")
            if (state.access?.ownerDeviceId != access.ownerDeviceId) {
                past.clear()
                future.clear()
                val restored = draft?.let { decodeDrawing(it.payload, draft = true) }
                state = Editor(drawing = restored ?: Drawing(), draftFailed = draft != null && restored == null)
                draftId = draft?.id ?: randomUuid()
            }
            hiddenId = feed.local("drawingHidden")?.id ?: randomUuid()
            sentId = feed.entries.firstOrNull {
                it.kind == "drawing" && it.parentId.isEmpty() && it.shared &&
                    it.ownerDeviceId == access.ownerDeviceId && it.pairId == access.pairId
            }?.id ?: randomUuid()
            state = state.copy(access = access, busy = false, result = null)
            if (state.saving) saveDraft()
        }
        val received = feed.incoming()
        token = received?.hiddenToken()
        val image = received?.let { decodeDrawing(it.payload) }
        state = state.copy(incoming = image, invalid = received != null && image == null,
            hidden = token != null && feed.local("drawingHidden")?.payload == token)
    }

    fun edit(next: Drawing) {
        if (next == state.drawing) return
        if (past.size == 64) past.removeFirst()
        past.addLast(state.drawing)
        future.clear()
        replace(next)
    }

    fun undo() {
        val previous = past.removeLastOrNull() ?: return
        future.addLast(state.drawing)
        replace(previous)
    }

    fun redo() {
        val next = future.removeLastOrNull() ?: return
        past.addLast(state.drawing)
        replace(next)
    }

    private fun replace(next: Drawing) {
        state = state.copy(drawing = next, undo = past.isNotEmpty(), redo = future.isNotEmpty(), result = null)
        saveDraft()
    }

    fun saveDraft() {
        val access = state.access ?: return
        val image = state.drawing
        val id = draftId
        val change = ++revision
        state = state.copy(saving = true, draftFailed = false)
        viewModelScope.launch {
            // Завершаем локальную запись и при немедленном уходе с экрана. Пропускаем устаревшие снимки.
            withContext(NonCancellable) {
                writes.withLock {
                    if (change != revision) return@withLock
                    val ok = save("drawingDraft", id, image.encode(), access)
                    if (change == revision && access == state.access) state = state.copy(saving = false, draftFailed = !ok)
                }
            }
        }
    }

    fun send() {
        if (!state.drawing.hasInk || !state.connected || state.busy) return
        commit("drawing", sentId, state.drawing.encode())
    }

    fun hide() {
        if (!state.connected || state.busy || state.hidden || state.incoming == null) return
        commit("drawingHidden", hiddenId, token ?: return)
    }

    private fun commit(kind: String, id: String, payload: String) {
        val access = state.access ?: return
        val current = session
        state = state.copy(busy = true, result = null)
        viewModelScope.launch {
            val ok = withContext(NonCancellable) { save(kind, id, payload, access) }
            if (current != session) return@launch
            state = state.copy(busy = false, result = when {
                kind == "drawing" -> if (ok) Result.Queued else Result.SendFailed
                !ok -> Result.HideFailed
                else -> null
            })
        }
    }

    private suspend fun save(kind: String, id: String, payload: String, access: PreferenceAccess) = try {
        repository.save(kind, id, payload, kind == "drawing", access)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
}
