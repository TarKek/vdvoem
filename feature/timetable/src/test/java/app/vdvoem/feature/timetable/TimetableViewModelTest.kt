package app.vdvoem.feature.timetable

import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.repository.LessonRepository
import app.vdvoem.core.domain.repository.PairRepository
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import app.vdvoem.feature.timetable.resources.Res as R
import app.vdvoem.feature.timetable.resources.timetable_error_loading
import app.vdvoem.feature.timetable.resources.timetable_error_missing
import app.vdvoem.feature.timetable.resources.timetable_error_save
import app.vdvoem.core.domain.time.*
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TimetableViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val viewModels = mutableListOf<TimetableViewModel>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `add lesson immediately uses the newly selected date`() = runViewModelTest {
        val viewModel = createViewModel()
        runCurrent()

        // 27 ноября 2026 — пятница. Раньше addLesson читал ещё не обновлённый state
        // и мог открыть черновик на предыдущем дне недели.
        viewModel.selectDate(LocalDate(2026, 11, 27))
        viewModel.addLesson()
        runCurrent()

        assertEquals(5, viewModel.state.value.draft?.weekday)
        assertEquals(LocalDate(2026, 11, 27), viewModel.state.value.selectedDate)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `refresh today moves the day but keeps the selected date`() = runViewModelTest {
        var now = LocalDate(2026, 11, 22)
        val viewModel = createViewModel { now }
        runCurrent()

        val selected = LocalDate(2026, 11, 23)
        viewModel.selectDate(selected)
        runCurrent()

        now = LocalDate(2026, 11, 23)
        viewModel.refreshToday()
        runCurrent()

        assertEquals(now, viewModel.state.value.today)
        assertEquals(selected, viewModel.state.value.selectedDate)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `lesson draft is restored in a new view model`() = runViewModelTest {
        val savedState = SavedStateHandle()
        val repository = FakeLessonRepository()
        val original = trackedViewModel(repository, savedState)
        original.edit(Lesson(id = "lesson-1", pairId = "pair", subject = "История", weekday = 5, startMinute = 540, endMinute = 585))
        original.update {
            it.copy(subject = "Математика", start = "10:15", end = "11:00", room = "204", teacher = "Ирина", textbookBy = "Варя")
        }
        runCurrent()
        val expected = original.state.value.draft
        original.viewModelScope.cancel()

        val restored = trackedViewModel(repository, savedState.recreated())
        runCurrent()

        assertEquals(expected, restored.state.value.draft)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `save clears saved draft only after success`() = runViewModelTest {
        val savedState = SavedStateHandle()
        val repository = FakeLessonRepository()
        val original = trackedViewModel(repository, savedState)
        original.addLesson(5)
        original.update { it.copy(subject = "Математика", room = "204") }
        original.save()
        runCurrent()

        assertEquals("Математика", repository.lessons.value.single().subject)
        assertTrue(repository.lessons.value.single().pairId.isNotBlank())
        assertNull(original.state.value.draft)
        assertTrue(savedState.keys().isEmpty())
        original.viewModelScope.cancel()
        val restored = trackedViewModel(repository, savedState.recreated())
        runCurrent()
        assertNull(restored.state.value.draft)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `dismiss clears saved new lesson`() = runViewModelTest {
        val savedState = SavedStateHandle()
        val repository = FakeLessonRepository()
        val original = trackedViewModel(repository, savedState)
        original.addLesson(5)
        original.update { it.copy(subject = "Отменённый урок") }
        original.dismiss()
        original.viewModelScope.cancel()

        val restored = trackedViewModel(repository, savedState.recreated())
        runCurrent()
        assertNull(restored.state.value.draft)
        assertTrue(savedState.keys().isEmpty())
        restored.viewModelScope.cancel()
    }

    @Test
    fun `failed save preserves lesson for recreation and retry`() = runViewModelTest {
        val savedState = SavedStateHandle()
        val repository = FakeLessonRepository().apply { failSave = true }
        val original = trackedViewModel(repository, savedState)
        original.addLesson(5)
        original.update { it.copy(subject = "Математика", textbookBy = "Варя") }
        original.save()
        runCurrent()

        assertEquals(R.string.timetable_error_save, original.state.value.draft?.error)
        original.viewModelScope.cancel()
        val restored = trackedViewModel(repository, savedState.recreated())
        runCurrent()
        assertEquals("Варя", restored.state.value.draft?.textbookBy)
        repository.failSave = false
        restored.save()
        runCurrent()
        assertNull(restored.state.value.draft)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `restored edit waits for initial lessons and preserves lesson identity`() = runViewModelTest {
        val lesson = Lesson(
            id = "lesson-1", pairId = "original-pair", subject = "История", weekday = 5,
            startMinute = 540, endMinute = 585, updatedAt = 9_000_000_000_000L
        )
        val repository = FakeLessonRepository().apply { lessons.value = listOf(lesson) }
        val savedState = SavedStateHandle()
        val original = trackedViewModel(repository, savedState)
        original.edit(lesson)
        original.update { it.copy(subject = "Математика") }
        runCurrent()
        original.viewModelScope.cancel()
        val initialEmission = CompletableDeferred<Unit>()
        repository.initialEmission = initialEmission

        val restored = trackedViewModel(repository, savedState.recreated())
        runCurrent()
        restored.save()
        runCurrent()

        assertTrue(repository.savedLessons.isEmpty())
        assertEquals("lesson-1", restored.state.value.draft?.id)
        assertEquals(R.string.timetable_error_loading, restored.state.value.draft?.error)

        initialEmission.complete(Unit)
        runCurrent()
        restored.save()
        runCurrent()

        assertEquals("lesson-1", repository.savedLessons.single().id)
        assertEquals("original-pair", repository.savedLessons.single().pairId)
        assertEquals(lesson.updatedAt + 1, repository.savedLessons.single().updatedAt)
        assertEquals("Математика", repository.lessons.value.single().subject)
        assertNull(restored.state.value.draft)
    }

    @Test
    fun `deleted restored lesson stays a draft and is not recreated`() = runViewModelTest {
        val lesson = Lesson(
            id = "lesson-1", pairId = "pair", subject = "История", weekday = 5,
            startMinute = 540, endMinute = 585
        )
        val repository = FakeLessonRepository().apply { lessons.value = listOf(lesson) }
        val savedState = SavedStateHandle()
        val original = trackedViewModel(repository, savedState)
        original.edit(lesson)
        original.update { it.copy(room = "Несохранённые правки") }
        runCurrent()
        original.viewModelScope.cancel()
        repository.lessons.value = listOf(lesson.copy(deletedAt = 789L))

        val restoredState = savedState.recreated()
        val restored = trackedViewModel(repository, restoredState)
        runCurrent()
        restored.save()
        runCurrent()

        assertTrue(repository.savedLessons.isEmpty())
        assertEquals("lesson-1", restored.state.value.draft?.id)
        assertEquals("Несохранённые правки", restored.state.value.draft?.room)
        assertEquals(R.string.timetable_error_missing, restored.state.value.draft?.error)
        restored.viewModelScope.cancel()

        val recreatedAgain = trackedViewModel(repository, restoredState.recreated())
        runCurrent()
        assertEquals(R.string.timetable_error_missing, recreatedAgain.state.value.draft?.error)
        assertEquals("Несохранённые правки", recreatedAgain.state.value.draft?.room)
    }

    @Test
    fun `millis until next midnight includes a one second safety margin`() {
        assertEquals(
            43_201_000L,
            millisUntilNextMidnight(LocalDateTime(2026, 11, 22, 12, 0))
        )
        assertEquals(
            2_000L,
            millisUntilNextMidnight(LocalDateTime(2026, 11, 22, 23, 59, 59))
        )
    }

    private fun createViewModel(
        todayProvider: () -> LocalDate = { LocalDate(2026, 11, 22) }
    ) = TimetableViewModel(
        repository = FakeLessonRepository(),
        pairRepository = FakePairRepository(),
        todayProvider = todayProvider
    ).also { viewModels += it }

    private fun trackedViewModel(repository: LessonRepository, savedState: SavedStateHandle) =
        TimetableViewModel(repository, FakePairRepository(), savedStateHandle = savedState)
            .also { viewModels += it }

    private fun runViewModelTest(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            viewModels.forEach { it.viewModelScope.cancel() }
        }
    }

    @Test
    fun `double save writes once and leaves the next draft open`() = runViewModelTest {
        val repository = FakeLessonRepository()
        val handle = SavedStateHandle()
        val vm = trackedViewModel(repository, handle)
        vm.addLesson(1)
        vm.update { it.copy(subject = "first") }
        vm.save()
        vm.save()
        vm.addLesson(2)
        vm.update { it.copy(subject = "next") }
        runCurrent()
        assertEquals("first", repository.savedLessons.single().subject)
        assertEquals("next", vm.state.value.draft?.subject)
        assertEquals("next", handle.get<String>("lesson.draft.subject"))
    }

    private class FakeLessonRepository : LessonRepository {
        var failSave = false
        var initialEmission: CompletableDeferred<Unit>? = null
        val savedLessons = mutableListOf<Lesson>()
        val lessons = MutableStateFlow<List<Lesson>>(emptyList())

        override fun observe(): Flow<List<Lesson>> = flow {
            initialEmission?.await()
            emitAll(lessons)
        }
        override fun observeIncludingDeleted(): Flow<List<Lesson>> = lessons
        override suspend fun save(lesson: Lesson) {
            check(!failSave) { "disk full" }
            savedLessons += lesson
            lessons.value = lessons.value.filterNot { it.id == lesson.id } + lesson
        }
        override suspend fun delete(lesson: Lesson) = Unit
    }

    private class FakePairRepository : PairRepository {
        private val pair = MutableStateFlow<Pair?>(null)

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
