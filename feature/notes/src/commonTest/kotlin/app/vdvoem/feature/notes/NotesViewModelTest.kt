package app.vdvoem.feature.notes

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.vdvoem.feature.notes.data.Note
import app.vdvoem.feature.notes.data.NotesRepository
import app.vdvoem.feature.notes.resources.notes_error_loading
import app.vdvoem.feature.notes.resources.notes_error_missing
import app.vdvoem.feature.notes.resources.notes_error_save
import app.vdvoem.feature.notes.resources.Res as R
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NotesViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `edited note draft is restored in a new view model`() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val savedState = SavedStateHandle()
        val original = NotesViewModel(repository, savedState)
        original.edit(Note("note-1", "Список", "Исходный текст", 10L, 20L))
        original.update { it.copy(title = "Идеи на выходные", body = "Музей\nПрогулка") }
        runCurrent()
        val expected = original.state.value.draft
        original.viewModelScope.cancel()

        val restored = NotesViewModel(repository, savedState.recreated())
        runCurrent()

        assertEquals(expected, restored.state.value.draft)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `new note draft stays open after recreation even when empty`() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val savedState = SavedStateHandle()
        val original = NotesViewModel(repository, savedState)
        original.addNote()
        original.viewModelScope.cancel()

        val restored = NotesViewModel(repository, savedState.recreated())
        runCurrent()

        assertEquals(NoteDraft(), restored.state.value.draft)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `successful save clears saved draft and prevents reopening`() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val savedState = SavedStateHandle()
        val original = NotesViewModel(repository, savedState)
        original.addNote()
        original.update { it.copy(body = "Не потерять мысль") }
        original.save()
        runCurrent()

        assertEquals("Не потерять мысль", repository.notes.value.single().body)
        assertNull(original.state.value.draft)
        assertTrue(savedState.keys().isEmpty())
        original.viewModelScope.cancel()
        val restored = NotesViewModel(repository, savedState.recreated())
        runCurrent()
        assertNull(restored.state.value.draft)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `dismiss clears saved draft`() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val savedState = SavedStateHandle()
        val original = NotesViewModel(repository, savedState)
        original.addNote()
        original.update { it.copy(title = "Отменённая запись") }
        original.dismiss()
        original.viewModelScope.cancel()

        val restored = NotesViewModel(repository, savedState.recreated())
        runCurrent()
        assertNull(restored.state.value.draft)
        assertTrue(savedState.keys().isEmpty())
        restored.viewModelScope.cancel()
    }

    @Test
    fun `failed save keeps draft available for retry and recreation`() = runTest(dispatcher) {
        val repository = FakeNotesRepository().apply { failSave = true }
        val savedState = SavedStateHandle()
        val original = NotesViewModel(repository, savedState)
        original.addNote()
        original.update { it.copy(title = "Планы", body = "Черновик останется") }
        original.save()
        runCurrent()

        assertNotNull(original.state.value.draft)
        assertEquals(R.string.notes_error_save, original.state.value.draft?.error)
        original.viewModelScope.cancel()
        val restored = NotesViewModel(repository, savedState.recreated())
        runCurrent()
        assertEquals("Черновик останется", restored.state.value.draft?.body)
        repository.failSave = false
        restored.save()
        runCurrent()
        assertNull(restored.state.value.draft)
        assertEquals("Планы", repository.notes.value.single().title)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `restored edit waits for initial notes and preserves id and creation time`() = runTest(dispatcher) {
        val note = Note("note-1", "Исходная", "Текст", createdAt = 123L, updatedAt = 456L)
        val repository = FakeNotesRepository().apply { notes.value = listOf(note) }
        val savedState = SavedStateHandle()
        val original = NotesViewModel(repository, savedState)
        original.edit(note)
        original.update { it.copy(title = "Новая версия") }
        runCurrent()
        original.viewModelScope.cancel()
        val initialEmission = CompletableDeferred<Unit>()
        repository.initialEmission = initialEmission

        val restored = NotesViewModel(repository, savedState.recreated())
        try {
            runCurrent()
            restored.save()
            runCurrent()

            assertTrue(repository.savedNotes.isEmpty())
            assertEquals("note-1", restored.state.value.draft?.id)
            assertEquals(R.string.notes_error_loading, restored.state.value.draft?.error)

            initialEmission.complete(Unit)
            runCurrent()
            restored.save()
            runCurrent()

            assertEquals("note-1", repository.savedNotes.single().id)
            assertEquals(123L, repository.savedNotes.single().createdAt)
            assertEquals("Новая версия", repository.notes.value.single().title)
            assertNull(restored.state.value.draft)
        } finally {
            restored.viewModelScope.cancel()
        }
    }

    @Test
    fun `deleted restored note stays a draft and is not recreated`() = runTest(dispatcher) {
        val note = Note("note-1", "Удалённая", "Исходный текст", 123L, 456L)
        val repository = FakeNotesRepository().apply { notes.value = listOf(note) }
        val savedState = SavedStateHandle()
        val original = NotesViewModel(repository, savedState)
        original.edit(note)
        original.update { it.copy(body = "Несохранённые правки") }
        runCurrent()
        original.viewModelScope.cancel()
        repository.notes.value = emptyList()

        val restoredState = savedState.recreated()
        val restored = NotesViewModel(repository, restoredState)
        try {
            runCurrent()
            restored.save()
            runCurrent()

            assertTrue(repository.savedNotes.isEmpty())
            assertEquals("note-1", restored.state.value.draft?.id)
            assertEquals("Несохранённые правки", restored.state.value.draft?.body)
            assertEquals(R.string.notes_error_missing, restored.state.value.draft?.error)
        } finally {
            restored.viewModelScope.cancel()
        }
        val recreatedAgain = NotesViewModel(repository, restoredState.recreated())
        try {
            runCurrent()
            assertEquals(R.string.notes_error_missing, recreatedAgain.state.value.draft?.error)
            assertEquals("Несохранённые правки", recreatedAgain.state.value.draft?.body)
        } finally {
            recreatedAgain.viewModelScope.cancel()
        }
    }

    @Test
    fun `double save writes once and leaves the next identical draft open`() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val handle = SavedStateHandle()
        val vm = NotesViewModel(repository, handle)
        vm.addNote()
        vm.update { it.copy(body = "text") }
        vm.save()
        vm.save()
        vm.dismiss()
        vm.addNote()
        vm.update { it.copy(body = "text") }
        runCurrent()
        assertEquals(1, repository.savedNotes.size)
        assertEquals("text", vm.state.value.draft?.body)
        assertEquals("text", handle.get<String>("note.draft.body"))
        vm.viewModelScope.cancel()
    }

    private class FakeNotesRepository : NotesRepository {
        var failSave = false
        var initialEmission: CompletableDeferred<Unit>? = null
        val savedNotes = mutableListOf<Note>()
        val notes = MutableStateFlow<List<Note>>(emptyList())
        override fun observeAll(): Flow<List<Note>> = flow {
            initialEmission?.await()
            emitAll(notes)
        }
        override suspend fun save(note: Note) {
            check(!failSave) { "disk full" }
            savedNotes += note
            notes.value = notes.value.filterNot { it.id == note.id } + note
        }
        override suspend fun delete(id: String) {
            notes.value = notes.value.filterNot { it.id == id }
        }
    }
}

private fun SavedStateHandle.recreated(): SavedStateHandle = SavedStateHandle(
    keys().associateWith { key ->
        get<Any?>(key).also { value ->
            check(value == null || value is String || value is Boolean || value is Long || value is Int)
        }
    }
)
