package app.vdvoem.feature.tasks

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.device.DeviceIdentity
import app.vdvoem.core.domain.model.SharedTask
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.repository.TaskRepository
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.feature.tasks.resources.*
import app.vdvoem.feature.tasks.resources.Res as R
import org.jetbrains.compose.resources.StringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** Черновик общего дела: null — редактор закрыт. */
data class TaskDraft(
    val id: String? = null,
    val title: String = "",
    val note: String = "",
    val dueAt: Long? = null,
    val isCompleted: Boolean = false,
    val error: StringResource? = null
)

data class TasksUiState(
    val tasks: List<SharedTask> = emptyList(),
    val draft: TaskDraft? = null,
    val pendingDelete: SharedTask? = null,
    val isLoading: Boolean = true,
    val error: StringResource? = null
) {
    val isEmpty: Boolean
        get() = !isLoading && tasks.isEmpty()
}

/** Общие дела пары: local-first, с мягким удалением и LWW-синхронизацией. */
class TasksViewModel(
    private val repository: TaskRepository,
    private val pairRepository: PairRepository,
    private val deviceIdentity: DeviceIdentity,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val draft = MutableStateFlow(restoreDraft())
    private var revision = 0L
    private var savingRevision: Long? = null
    private val pendingDelete = MutableStateFlow<SharedTask?>(null)
    private val error = MutableStateFlow<StringResource?>(null)
    private val _state = MutableStateFlow(TasksUiState(draft = draft.value))
    private var loadedTasks: List<SharedTask>? = null

    val state: StateFlow<TasksUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val tasks = repository.observe().onEach { items ->
                loadedTasks = items.filter { it.deletedAt == null }
            }.catch {
                error.value = R.string.tasks_error_load
                emit(emptyList())
            }
            combine(tasks, draft, pendingDelete, error) { items, editing, deleting, message ->
                TasksUiState(
                    tasks = items,
                    draft = editing,
                    pendingDelete = deleting,
                    isLoading = false,
                    error = message
                )
            }.collect { _state.value = it }
        }
    }

    fun addTask() {
        setDraft(TaskDraft())
    }

    fun edit(task: SharedTask) {
        setDraft(TaskDraft(
            id = task.id,
            title = task.title,
            note = task.note,
            dueAt = task.dueAt,
            isCompleted = task.isCompleted
        ))
    }

    fun update(transform: (TaskDraft) -> TaskDraft) {
        setDraft(draft.value?.let(transform))
    }

    fun dismiss() {
        setDraft(null)
    }

    fun dismissError() {
        error.value = null
    }

    fun save() {
        val current = draft.value ?: return
        val version = revision
        if (savingRevision == version) return
        val title = current.title.trim()
        if (title.isEmpty()) {
            setDraft(current.copy(error = R.string.tasks_error_empty_title))
            return
        }
        savingRevision = version
        viewModelScope.launch {
            try {
                if (current.id != null && loadedTasks == null) {
                    if (revision == version) setDraft(current.copy(error = R.string.tasks_error_loading))
                    return@launch
                }
                val existing = current.id?.let { id -> loadedTasks?.firstOrNull { it.id == id } }
                if (current.id != null && existing == null) {
                    if (revision == version) setDraft(current.copy(error = R.string.tasks_error_missing))
                    return@launch
                }
                val pairId = existing?.pairId?.takeIf { it.isNotBlank() }
                    ?: pairRepository.getOrCreateLocal().id
                val now = currentTimeMillis()
                val task = if (existing == null) {
                    SharedTask.create(
                        id = randomUuid(),
                        pairId = pairId,
                        createdBy = deviceIdentity.deviceId(),
                        title = title,
                        note = current.note,
                        dueAt = current.dueAt,
                        now = now
                    )
                } else {
                    existing.copy(pairId = pairId).edit(title = title, note = current.note, dueAt = current.dueAt, now = now)
                }
                repository.save(task)
                if (revision == version) setDraft(null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (revision == version) setDraft(current.copy(error = R.string.tasks_error_save))
            } finally {
                if (savingRevision == version) savingRevision = null
            }
        }
    }

    fun toggleCompleted(task: SharedTask) {
        viewModelScope.launch {
            runCatching {
                repository.save(task.withCompletion(!task.isCompleted, currentTimeMillis()))
            }.onFailure {
                error.value = R.string.tasks_error_save
            }
        }
    }

    fun requestDelete() {
        val current = draft.value ?: return
        val id = current.id ?: return
        pendingDelete.value = _state.value.tasks.firstOrNull { it.id == id } ?: return
    }

    fun cancelDelete() {
        pendingDelete.value = null
    }

    fun confirmDelete() {
        val task = pendingDelete.value ?: return
        val version = revision
        pendingDelete.value = null
        viewModelScope.launch {
            runCatching { repository.delete(task) }
                .onSuccess {
                    if (revision == version && draft.value?.id == task.id) setDraft(null)
                }
                .onFailure { error.value = R.string.tasks_error_save }
        }
    }

    private fun restoreDraft(): TaskDraft? {
        if (savedStateHandle.get<Boolean>("task.draft.open") != true) return null
        return TaskDraft(
            id = savedStateHandle["task.draft.id"],
            title = savedStateHandle["task.draft.title"] ?: "",
            note = savedStateHandle["task.draft.note"] ?: "",
            dueAt = savedStateHandle["task.draft.dueAt"],
            isCompleted = savedStateHandle["task.draft.completed"] ?: false,
            error = when (savedStateHandle.get<String>("task.draft.error")) {
                "empty" -> R.string.tasks_error_empty_title
                "loading" -> R.string.tasks_error_loading
                "missing" -> R.string.tasks_error_missing
                "save" -> R.string.tasks_error_save
                else -> null
            }
        )
    }

    private fun setDraft(value: TaskDraft?) {
        revision++
        if (value == null) {
            savedStateHandle.keys().filter { it.startsWith("task.draft.") }
                .forEach { savedStateHandle.remove<Any?>(it) }
        } else {
            savedStateHandle["task.draft.open"] = true
            savedStateHandle["task.draft.id"] = value.id
            savedStateHandle["task.draft.title"] = value.title
            savedStateHandle["task.draft.note"] = value.note
            savedStateHandle["task.draft.dueAt"] = value.dueAt
            savedStateHandle["task.draft.completed"] = value.isCompleted
            savedStateHandle["task.draft.error"] = when (value.error) {
                R.string.tasks_error_empty_title -> "empty"
                R.string.tasks_error_loading -> "loading"
                R.string.tasks_error_missing -> "missing"
                R.string.tasks_error_save -> "save"
                else -> null
            }
        }
        draft.value = value
        _state.value = _state.value.copy(draft = value)
    }
}
