package app.vdvoem.feature.tasks

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.device.DeviceIdentity
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.SharedTask
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.repository.TaskRepository
import app.vdvoem.feature.tasks.resources.tasks_error_loading
import app.vdvoem.feature.tasks.resources.tasks_error_missing
import app.vdvoem.feature.tasks.resources.tasks_error_save
import app.vdvoem.feature.tasks.resources.Res as R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TasksViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `edited task draft is restored in a new view model`() = runTest(dispatcher) {
        val repository = FakeTaskRepository()
        val savedState = SavedStateHandle()
        val original = createViewModel(repository, savedState)
        original.edit(SharedTask(id = "task-1", pairId = "pair-1", title = "Продукты", isCompleted = true))
        original.update { it.copy(title = "Ужин", note = "Купить сыр", dueAt = 1_800_000L) }
        runCurrent()
        val expected = original.state.value.draft
        original.viewModelScope.cancel()

        val restored = createViewModel(repository, savedState.recreated())
        runCurrent()

        assertEquals(expected, restored.state.value.draft)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `successful save clears saved draft`() = runTest(dispatcher) {
        val repository = FakeTaskRepository()
        val savedState = SavedStateHandle()
        val viewModel = createViewModel(repository, savedState)
        viewModel.addTask()
        viewModel.update { it.copy(title = "Ужин", note = "Купить сыр", dueAt = 1_800_000L) }
        viewModel.save()
        runCurrent()

        assertEquals("pair-1", repository.tasks.value.single().pairId)
        assertEquals("Ужин", repository.tasks.value.single().title)
        assertNull(viewModel.state.value.draft)
        assertTrue(savedState.keys().isEmpty())
        viewModel.viewModelScope.cancel()
        val restored = createViewModel(repository, savedState.recreated())
        runCurrent()
        assertNull(restored.state.value.draft)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `new task creates a real local pair before profile setup`() = runTest(dispatcher) {
        val repository = FakeTaskRepository()
        val pairRepository = FakePairRepository(initialPair = null)
        val viewModel = createViewModel(repository, SavedStateHandle(), pairRepository)
        viewModel.addTask()
        viewModel.update { it.copy(title = "Первое дело") }
        viewModel.save()
        runCurrent()

        val pairId = pairRepository.current()?.id
        assertTrue(!pairId.isNullOrBlank() && pairId != "local")
        assertEquals(pairId, repository.tasks.value.single().pairId)
        assertNull(viewModel.state.value.draft)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `dismiss clears new draft`() = runTest(dispatcher) {
        val repository = FakeTaskRepository()
        val savedState = SavedStateHandle()
        val viewModel = createViewModel(repository, savedState)
        viewModel.addTask()
        viewModel.update { it.copy(title = "Отмена") }
        viewModel.dismiss()
        viewModel.viewModelScope.cancel()

        val restored = createViewModel(repository, savedState.recreated())
        runCurrent()
        assertNull(restored.state.value.draft)
        assertTrue(savedState.keys().isEmpty())
        restored.viewModelScope.cancel()
    }

    @Test
    fun `failed save preserves draft for recreation and retry`() = runTest(dispatcher) {
        val repository = FakeTaskRepository().apply { failSave = true }
        val savedState = SavedStateHandle()
        val viewModel = createViewModel(repository, savedState)
        viewModel.addTask()
        viewModel.update { it.copy(title = "Сходить в магазин", note = "Список") }
        viewModel.save()
        runCurrent()

        assertEquals(R.string.tasks_error_save, viewModel.state.value.draft?.error)
        viewModel.viewModelScope.cancel()
        val restored = createViewModel(repository, savedState.recreated())
        runCurrent()
        assertEquals("Список", restored.state.value.draft?.note)
        repository.failSave = false
        restored.save()
        runCurrent()
        assertNull(restored.state.value.draft)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `restored edit waits for initial tasks and preserves task identity`() = runTest(dispatcher) {
        val task = SharedTask(
            id = "task-1", pairId = "pair-1", title = "Исходное дело", isCompleted = true,
            createdBy = "other-device", createdAt = 123L, updatedAt = 456L, version = 7L
        )
        val repository = FakeTaskRepository().apply { tasks.value = listOf(task) }
        val savedState = SavedStateHandle()
        val original = createViewModel(repository, savedState)
        original.edit(task)
        original.update { it.copy(title = "Обновлённое дело") }
        runCurrent()
        original.viewModelScope.cancel()
        val initialEmission = CompletableDeferred<Unit>()
        repository.initialEmission = initialEmission

        val restored = createViewModel(repository, savedState.recreated())
        try {
            runCurrent()
            restored.save()
            runCurrent()

            assertTrue(repository.savedTasks.isEmpty())
            assertEquals("task-1", restored.state.value.draft?.id)
            assertEquals(R.string.tasks_error_loading, restored.state.value.draft?.error)

            initialEmission.complete(Unit)
            runCurrent()
            restored.save()
            runCurrent()

            val saved = repository.savedTasks.single()
            assertEquals("task-1", saved.id)
            assertEquals("pair-1", saved.pairId)
            assertEquals(123L, saved.createdAt)
            assertEquals("other-device", saved.createdBy)
            assertTrue(saved.isCompleted)
            assertEquals(8L, saved.version)
            assertEquals("Обновлённое дело", repository.tasks.value.single().title)
            assertNull(restored.state.value.draft)
        } finally {
            restored.viewModelScope.cancel()
        }
    }

    @Test
    fun `deleted restored task stays a draft and is not recreated`() = runTest(dispatcher) {
        val task = SharedTask(id = "task-1", pairId = "pair-1", title = "Удалённое дело")
        val repository = FakeTaskRepository().apply { tasks.value = listOf(task) }
        val savedState = SavedStateHandle()
        val original = createViewModel(repository, savedState)
        original.edit(task)
        original.update { it.copy(note = "Несохранённые правки") }
        runCurrent()
        original.viewModelScope.cancel()
        repository.tasks.value = emptyList()

        val restoredState = savedState.recreated()
        val restored = createViewModel(repository, restoredState)
        try {
            runCurrent()
            restored.save()
            runCurrent()

            assertTrue(repository.savedTasks.isEmpty())
            assertEquals("task-1", restored.state.value.draft?.id)
            assertEquals("Несохранённые правки", restored.state.value.draft?.note)
            assertEquals(R.string.tasks_error_missing, restored.state.value.draft?.error)
        } finally {
            restored.viewModelScope.cancel()
        }
        val recreatedAgain = createViewModel(repository, restoredState.recreated())
        try {
            runCurrent()
            assertEquals(R.string.tasks_error_missing, recreatedAgain.state.value.draft?.error)
            assertEquals("Несохранённые правки", recreatedAgain.state.value.draft?.note)
        } finally {
            recreatedAgain.viewModelScope.cancel()
        }
    }

    private fun createViewModel(
        repository: TaskRepository,
        savedState: SavedStateHandle,
        pairRepository: PairRepository = FakePairRepository()
    ) = TasksViewModel(
        repository = repository,
        pairRepository = pairRepository,
        deviceIdentity = object : DeviceIdentity {
            override suspend fun deviceId() = "device-1"
        },
        savedStateHandle = savedState
    )

    @Test
    fun `double save writes once and leaves the next draft open`() = runTest(dispatcher) {
        val repository = FakeTaskRepository()
        val handle = SavedStateHandle()
        val vm = createViewModel(repository, handle)
        vm.addTask()
        vm.update { it.copy(title = "first") }
        vm.save()
        vm.save()
        vm.addTask()
        vm.update { it.copy(title = "next") }
        runCurrent()
        assertEquals("first", repository.savedTasks.single().title)
        assertEquals("next", vm.state.value.draft?.title)
        assertEquals("next", handle.get<String>("task.draft.title"))
        vm.viewModelScope.cancel()
    }

    private class FakeTaskRepository : TaskRepository {
        var failSave = false
        var initialEmission: CompletableDeferred<Unit>? = null
        val savedTasks = mutableListOf<SharedTask>()
        val tasks = MutableStateFlow<List<SharedTask>>(emptyList())
        override fun observe(): Flow<List<SharedTask>> = flow {
            initialEmission?.await()
            emitAll(tasks)
        }
        override fun observeIncludingDeleted(): Flow<List<SharedTask>> = tasks
        override suspend fun save(task: SharedTask) {
            check(!failSave) { "disk full" }
            savedTasks += task
            tasks.value = tasks.value.filterNot { it.id == task.id } + task
        }
        override suspend fun delete(task: SharedTask) {
            tasks.value = tasks.value.filterNot { it.id == task.id }
        }
    }

    private class FakePairRepository(initialPair: Pair? = Pair("pair-1", "", "", 0L)) : PairRepository {
        private val pair = MutableStateFlow(initialPair)
        override fun observe(): Flow<Pair?> = pair
        override suspend fun save(pair: Pair) { this.pair.value = pair }
        override suspend fun current(): Pair? = pair.value
    }
}

private fun SavedStateHandle.recreated(): SavedStateHandle = SavedStateHandle(
    keys().associateWith { key ->
        get<Any?>(key).also { value ->
            check(value == null || value is String || value is Boolean || value is Long || value is Int)
        }
    }
)
