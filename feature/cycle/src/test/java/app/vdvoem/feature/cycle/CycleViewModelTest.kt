package app.vdvoem.feature.cycle

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.model.Flow as PeriodFlow
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.repository.CycleRepository
import app.vdvoem.core.domain.repository.PairRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.time.LocalDate
import app.vdvoem.core.domain.time.Dates

@OptIn(ExperimentalCoroutinesApi::class)
class CycleViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `first period uses the real pair id and remains visible`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val viewModel = CycleViewModel(repository, FakePairRepository())
        runCurrent()

        viewModel.startPeriodToday()
        runCurrent()

        assertEquals("pair-real", repository.days.value.single().pairId)
        assertFalse(viewModel.state.value.isEmpty)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `first period creates a local pair before profile setup`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val pairRepository = FakePairRepository(initialPair = null)
        val viewModel = CycleViewModel(repository, pairRepository)
        viewModel.startPeriodToday()
        runCurrent()

        val pairId = pairRepository.current()?.id
        assertTrue(!pairId.isNullOrBlank() && pairId != "local")
        assertEquals(pairId, repository.days.value.single().pairId)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `day draft is restored in a new view model`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val savedState = SavedStateHandle()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        original.openDay(LocalDate.of(2026, 12, 2))
        original.updateDraft {
            it.copy(period = true, flow = PeriodFlow.HEAVY, symptoms = setOf("cramps", "fatigue"), mood = "calm", weight = "63,4", note = "Нужен отдых")
        }
        runCurrent()
        val expected = original.state.value.sheet
        original.viewModelScope.cancel()

        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        runCurrent()

        assertEquals(expected, restored.state.value.sheet)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `period sheet is restored in a new view model`() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val repository = FakeCycleRepository()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        original.openPeriodSheet()
        original.viewModelScope.cancel()

        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        runCurrent()
        assertEquals(CycleSheet.Period, restored.state.value.sheet)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `first saved day uses real pair and clears saved draft`() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val repository = FakeCycleRepository()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        original.openDay(LocalDate.of(2026, 12, 2))
        original.updateDraft { it.copy(period = true, flow = PeriodFlow.LIGHT, note = "Первый день") }
        original.saveDraft()
        runCurrent()

        assertEquals("pair-real", repository.days.value.single().pairId)
        assertEquals("Первый день", repository.days.value.single().note)
        assertNull(original.state.value.sheet)
        assertTrue(savedState.keys().isEmpty())
        original.viewModelScope.cancel()
        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        runCurrent()
        assertNull(restored.state.value.sheet)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `dismiss clears saved day and period sheet`() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val repository = FakeCycleRepository()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        original.openDay(LocalDate.of(2026, 12, 2))
        original.updateDraft { it.copy(note = "Отмена") }
        original.dismissSheet()
        assertTrue(savedState.keys().isEmpty())
        original.openPeriodSheet()
        original.dismissSheet()
        original.viewModelScope.cancel()

        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        runCurrent()
        assertNull(restored.state.value.sheet)
        assertTrue(savedState.keys().isEmpty())
        restored.viewModelScope.cancel()
    }

    @Test
    fun `failed day save preserves draft for recreation and retry`() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val repository = FakeCycleRepository().apply { failSave = true }
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        original.openDay(LocalDate.of(2026, 12, 2))
        original.updateDraft { it.copy(note = "Сохранить после ошибки", weight = "63,4") }
        original.saveDraft()
        runCurrent()

        assertIs<CycleSheet.Day>(original.state.value.sheet)
        assertEquals(R.string.cycle_error_save, original.state.value.error)
        original.viewModelScope.cancel()
        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        runCurrent()
        assertEquals("Сохранить после ошибки", assertIs<CycleSheet.Day>(restored.state.value.sheet).draft.note)
        repository.failSave = false
        restored.saveDraft()
        runCurrent()
        assertNull(restored.state.value.sheet)
        assertEquals(63.4f, repository.days.value.single().weight)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `failed period save keeps period sheet open`() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val repository = FakeCycleRepository().apply { failSave = true }
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        original.openPeriodSheet()
        original.startPeriodAt(Dates.toPickerMillis(Dates.startOfDay(LocalDate.of(2026, 12, 2))))
        runCurrent()

        assertEquals(CycleSheet.Period, original.state.value.sheet)
        assertEquals(R.string.cycle_error_save, original.state.value.error)
        original.viewModelScope.cancel()
        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        runCurrent()
        assertEquals(CycleSheet.Period, restored.state.value.sheet)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `invalid weight keeps complete draft after recreation`() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val repository = FakeCycleRepository()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        original.openDay(LocalDate.of(2026, 12, 2))
        original.updateDraft { it.copy(weight = "не число", note = "Не терять") }
        original.saveDraft()
        runCurrent()
        original.viewModelScope.cancel()

        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        runCurrent()
        val draft = assertIs<CycleSheet.Day>(restored.state.value.sheet).draft
        assertTrue(draft.weightError)
        assertEquals("Не терять", draft.note)
        assertTrue(repository.days.value.isEmpty())
        restored.viewModelScope.cancel()
    }

    @Test
    fun `restored edit waits for initial days and preserves record identity`() = runTest(dispatcher) {
        val date = LocalDate.of(2026, 12, 2)
        val day = CycleDay(
            id = "day-1", pairId = "pair-real", dateMillis = Dates.startOfDay(date),
            period = true, flow = PeriodFlow.LIGHT, note = "Исходная запись"
        )
        val repository = FakeCycleRepository().apply { days.value = listOf(day) }
        val savedState = SavedStateHandle()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        runCurrent()
        original.openDay(date)
        original.updateDraft { it.copy(note = "Новая версия") }
        original.viewModelScope.cancel()
        val initialEmission = CompletableDeferred<Unit>()
        repository.initialEmission = initialEmission

        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        try {
            runCurrent()
            restored.saveDraft()
            runCurrent()

            assertTrue(repository.savedDays.isEmpty())
            assertEquals("Новая версия", assertIs<CycleSheet.Day>(restored.state.value.sheet).draft.note)
            assertEquals(R.string.cycle_error_loading, restored.state.value.error)

            initialEmission.complete(Unit)
            runCurrent()
            restored.saveDraft()
            runCurrent()

            assertEquals("day-1", repository.savedDays.single().id)
            assertEquals("pair-real", repository.savedDays.single().pairId)
            assertEquals("Новая версия", repository.days.value.single().note)
            assertNull(restored.state.value.sheet)
        } finally {
            restored.viewModelScope.cancel()
        }
    }

    @Test
    fun `deleted restored day stays a draft and is not recreated`() = runTest(dispatcher) {
        val date = LocalDate.of(2026, 12, 2)
        val day = CycleDay("day-1", "pair-real", Dates.startOfDay(date), note = "Исходная запись")
        val repository = FakeCycleRepository().apply { days.value = listOf(day) }
        val savedState = SavedStateHandle()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        runCurrent()
        original.openDay(date)
        original.updateDraft { it.copy(note = "Несохранённые правки") }
        original.viewModelScope.cancel()
        repository.days.value = listOf(day.copy(deletedAt = 789L))

        val restoredState = savedState.recreated()
        val restored = CycleViewModel(repository, FakePairRepository(), restoredState)
        try {
            runCurrent()
            restored.saveDraft()
            runCurrent()

            assertTrue(repository.savedDays.isEmpty())
            assertEquals("Несохранённые правки", assertIs<CycleSheet.Day>(restored.state.value.sheet).draft.note)
            assertEquals(R.string.cycle_error_missing, restored.state.value.error)
        } finally {
            restored.viewModelScope.cancel()
        }
        val recreatedAgain = CycleViewModel(repository, FakePairRepository(), restoredState.recreated())
        try {
            runCurrent()
            assertEquals(R.string.cycle_error_missing, recreatedAgain.state.value.error)
            assertEquals("Несохранённые правки", assertIs<CycleSheet.Day>(recreatedAgain.state.value.sheet).draft.note)
        } finally {
            recreatedAgain.viewModelScope.cancel()
        }
    }

    @Test
    fun `restored day does not overwrite a replacement record on the same date`() = runTest(dispatcher) {
        val date = LocalDate.of(2026, 12, 2)
        val day = CycleDay("day-1", "pair-real", Dates.startOfDay(date), note = "Исходная запись")
        val repository = FakeCycleRepository().apply { days.value = listOf(day) }
        val savedState = SavedStateHandle()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        runCurrent()
        original.openDay(date)
        original.updateDraft { it.copy(note = "Правки удалённой записи") }
        original.viewModelScope.cancel()
        repository.days.value = listOf(day.copy(id = "replacement", note = "Другая запись"))

        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        try {
            runCurrent()
            restored.saveDraft()
            runCurrent()

            assertTrue(repository.savedDays.isEmpty())
            assertEquals("Другая запись", repository.days.value.single().note)
            assertEquals(R.string.cycle_error_missing, restored.state.value.error)
            assertEquals("Правки удалённой записи", assertIs<CycleSheet.Day>(restored.state.value.sheet).draft.note)
        } finally {
            restored.viewModelScope.cancel()
        }
    }

    private class FakeCycleRepository : CycleRepository {
        var failSave = false
        var initialEmission: CompletableDeferred<Unit>? = null
        val savedDays = mutableListOf<CycleDay>()
        val days = MutableStateFlow<List<CycleDay>>(emptyList())
        val settings = MutableStateFlow<CycleSettings?>(null)
        override fun observeDays(): Flow<List<CycleDay>> = flow {
            initialEmission?.await()
            emitAll(days.map { records ->
                records.filter { it.pairId == "pair-real" && it.deletedAt == null }
            })
        }
        override fun observeDaysIncludingDeleted(): Flow<List<CycleDay>> = days
        override fun observeSettings(): Flow<CycleSettings?> = settings
        override fun observeSettingsIncludingDeleted(): Flow<List<CycleSettings>> = settings.map { listOfNotNull(it) }
        override suspend fun saveDay(day: CycleDay) {
            check(!failSave) { "disk full" }
            savedDays += day
            days.value = days.value.filterNot { it.id == day.id } + day
        }
        override suspend fun saveSettings(settings: CycleSettings) { this.settings.value = settings }
    }

    private class FakePairRepository(initialPair: Pair? = Pair("pair-real", "", "", 0L)) : PairRepository {
        private val pair = MutableStateFlow(initialPair)
        override fun observe(): Flow<Pair?> = pair
        override suspend fun save(pair: Pair) { this.pair.value = pair }
        override suspend fun current(): Pair? = pair.value
    }
}

private fun SavedStateHandle.recreated(): SavedStateHandle = SavedStateHandle(
    keys().associateWith { key ->
        get<Any?>(key).also { value ->
            check(value == null || value is String || value is Boolean || value is Long || value is Int ||
                value is ArrayList<*> && value.all { it is String })
        }
    }
)
