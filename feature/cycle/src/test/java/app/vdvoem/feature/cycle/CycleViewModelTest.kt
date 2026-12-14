package app.vdvoem.feature.cycle

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.cycle.CycleEstimateSource
import app.vdvoem.core.domain.cycle.CyclePhase
import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CyclePeriod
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
import kotlinx.coroutines.flow.combine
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
import kotlinx.datetime.LocalDate
import app.vdvoem.feature.cycle.resources.Res as R
import app.vdvoem.feature.cycle.resources.cycle_error_loading
import app.vdvoem.feature.cycle.resources.cycle_error_missing
import app.vdvoem.feature.cycle.resources.cycle_error_save
import app.vdvoem.feature.cycle.resources.cycle_error_dates
import app.vdvoem.feature.cycle.resources.cycle_error_future
import app.vdvoem.feature.cycle.resources.cycle_error_overlap
import app.vdvoem.core.domain.time.*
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

        assertEquals("pair-real", repository.periods.value.single().pairId)
        assertEquals(Dates.today(), repository.periods.value.single().start)
        assertNull(repository.periods.value.single().endInclusive)
        assertTrue(repository.days.value.isEmpty())
        assertFalse(viewModel.state.value.isEmpty)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `first period creates a local pair before profile setup`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val pairRepository = FakePairRepository(initialPair = null)
        val viewModel = CycleViewModel(repository, pairRepository)
        runCurrent()
        viewModel.startPeriodToday()
        runCurrent()

        val pairId = pairRepository.current()?.id
        assertTrue(!pairId.isNullOrBlank() && pairId != "local")
        assertEquals(pairId, repository.periods.value.single().pairId)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `day draft is restored in a new view model`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val savedState = SavedStateHandle()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        original.openDay(LocalDate(2026, 12, 2))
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
        runCurrent()
        original.openDay(LocalDate(2026, 12, 2))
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
        original.openDay(LocalDate(2026, 12, 2))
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
        runCurrent()
        original.openDay(LocalDate(2026, 12, 2))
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
    fun `failed period save preserves the complete draft for recreation and retry`() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val repository = FakeCycleRepository().apply { failSave = true }
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        runCurrent()
        original.openPeriodSheet()
        val start = Dates.today().minusDays(10)
        val end = start.plusDays(3)
        original.startPeriodAt(Dates.startOfDay(start))
        original.updatePeriodDraft { it.copy(endInclusive = end.toString(), ongoing = false) }
        val expected = assertIs<CycleSheet.PeriodEdit>(original.state.value.sheet).draft
        original.savePeriodDraft()
        runCurrent()

        assertEquals(expected, assertIs<CycleSheet.PeriodEdit>(original.state.value.sheet).draft)
        assertEquals(R.string.cycle_error_save, original.state.value.error)
        assertTrue(repository.periods.value.isEmpty())
        original.viewModelScope.cancel()
        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        runCurrent()
        assertEquals(expected, assertIs<CycleSheet.PeriodEdit>(restored.state.value.sheet).draft)
        assertEquals(R.string.cycle_error_save, restored.state.value.error)
        repository.failSave = false
        restored.savePeriodDraft()
        runCurrent()
        assertEquals(expected.id, repository.periods.value.single().id)
        assertEquals(end, repository.periods.value.single().endInclusive)
        assertNull(restored.state.value.sheet)
        assertNull(restored.state.value.error)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `invalid weight keeps complete draft after recreation`() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val repository = FakeCycleRepository()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        original.openDay(LocalDate(2026, 12, 2))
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
        val date = LocalDate(2026, 12, 2)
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
        val date = LocalDate(2026, 12, 2)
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
        val date = LocalDate(2026, 12, 2)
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

    @Test
    fun `picked past dates create an inclusive period only after saving the draft`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val savedState = SavedStateHandle()
        val viewModel = CycleViewModel(repository, FakePairRepository(), savedState)
        try {
            runCurrent()
            val start = Dates.today().minusDays(10)
            val end = start.plusDays(4)
            viewModel.startPeriodAt(Dates.startOfDay(start))
            val draft = assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft
            assertEquals(start.toString(), draft.start)
            assertTrue(draft.ongoing)
            assertTrue(repository.savedPeriods.isEmpty())

            viewModel.updatePeriodDraft { it.copy(endInclusive = end.toString(), ongoing = false) }
            viewModel.savePeriodDraft()
            runCurrent()

            val period = repository.periods.value.single()
            assertEquals(draft.id, period.id)
            assertEquals("pair-real", period.pairId)
            assertEquals(start, period.start)
            assertEquals(end, period.endInclusive)
            assertEquals(5, viewModel.state.value.hero.periodLength)
            assertEquals(0, viewModel.state.value.hero.averageLength)
            assertNull(viewModel.state.value.hero.expectedStart)
            assertFalse(viewModel.state.value.hero.ongoing)
            assertFalse(viewModel.state.value.isEmpty)
            assertNull(viewModel.state.value.sheet)
            assertTrue(savedState.keys().isEmpty())
            assertTrue(repository.days.value.isEmpty())
            assertTrue(repository.savedDays.isEmpty())
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `an ongoing period saves a nullable end without materializing later days`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            val start = Dates.today().minusDays(5)
            viewModel.startPeriodAt(Dates.startOfDay(start))
            viewModel.updatePeriodDraft { it.copy(endInclusive = Dates.today().toString(), ongoing = true) }
            viewModel.savePeriodDraft()
            runCurrent()

            assertNull(repository.periods.value.single().endInclusive)
            assertTrue(viewModel.state.value.hero.ongoing)
            assertFalse(viewModel.state.value.hero.periodToday)
            assertEquals(0, viewModel.state.value.hero.periodLength)
            assertNull(viewModel.state.value.hero.expectedStart)
            assertFalse(viewModel.state.value.marks.getValue(Dates.today()).period)

            viewModel.showMonth(start)
            runCurrent()
            assertEquals(listOf(start), viewModel.state.value.marks.values.filter { it.period }.map { it.date })
            viewModel.showMonth(Dates.today().plusDays(1))
            runCurrent()
            assertFalse(viewModel.state.value.marks.getValue(Dates.today().plusDays(1)).period)
            assertTrue(repository.days.value.isEmpty())
            assertEquals(1, repository.savedPeriods.size)
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `editing dates retains period identity and recalculates history and forecast`() = runTest(dispatcher) {
        val today = Dates.today()
        val first = period("first", today.minusDays(45), today.minusDays(41))
        val latest = period("latest", today.minusDays(15), today.minusDays(11))
        val repository = FakeCycleRepository().apply { periods.value = listOf(first, latest) }
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            assertEquals(30, viewModel.state.value.hero.averageLength)
            assertEquals(today.plusDays(15), viewModel.state.value.hero.expectedStart)

            viewModel.editPeriod(latest.id)
            assertTrue(assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft.wasExisting)
            viewModel.updatePeriodDraft { it.copy(start = latest.start.plusDays(2).toString()) }
            viewModel.savePeriodDraft()
            runCurrent()

            val edited = repository.periods.value.single { it.id == latest.id }
            assertEquals(latest.pairId, edited.pairId)
            assertEquals(latest.start.plusDays(2), edited.start)
            assertEquals(latest.endInclusive, edited.endInclusive)
            assertEquals(2, repository.periods.value.size)
            assertEquals(32, viewModel.state.value.hero.averageLength)
            assertEquals(4, viewModel.state.value.hero.periodLength)
            assertEquals(today.plusDays(19), viewModel.state.value.hero.expectedStart)
            assertEquals(CycleEstimateSource.HISTORY_PRELIMINARY, viewModel.state.value.hero.estimateSource)
            assertEquals(32, viewModel.state.value.history.single().length)
            assertEquals(listOf(32), viewModel.state.value.chart.lengths)
            assertEquals(1, repository.savedPeriods.size)
            assertTrue(repository.savedDays.isEmpty())

            viewModel.showMonth(latest.start)
            runCurrent()
            assertFalse(viewModel.state.value.marks.getValue(latest.start).period)
            viewModel.showMonth(edited.start)
            runCurrent()
            assertTrue(viewModel.state.value.marks.getValue(edited.start).period)
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `ending today requires confirmation and includes today in the same record`() = runTest(dispatcher) {
        val today = Dates.today()
        val open = period("open", today.minusDays(2))
        val repository = FakeCycleRepository().apply { periods.value = listOf(open) }
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            viewModel.endPeriodToday()
            val draft = assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft
            assertEquals(open.id, draft.id)
            assertEquals(today.toString(), draft.endInclusive)
            assertFalse(draft.ongoing)
            assertTrue(repository.savedPeriods.isEmpty())
            assertNull(repository.periods.value.single().endInclusive)

            viewModel.savePeriodDraft()
            runCurrent()

            val ended = repository.periods.value.single()
            assertEquals(open.id, ended.id)
            assertEquals(open.start, ended.start)
            assertEquals(today, ended.endInclusive)
            assertEquals(3, viewModel.state.value.hero.periodLength)
            assertFalse(viewModel.state.value.hero.ongoing)
            assertTrue(viewModel.state.value.hero.periodToday)
            assertEquals(CyclePhase.PERIOD, viewModel.state.value.hero.phase)
            assertTrue(viewModel.state.value.marks.getValue(today).period)
            assertTrue(repository.days.value.isEmpty())
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `deleting a period saves its tombstone and recalculates from remaining starts`() = runTest(dispatcher) {
        val today = Dates.today()
        val first = period("first", today.minusDays(59), today.minusDays(55))
        val second = period("second", today.minusDays(31), today.minusDays(27))
        val latest = period("latest", today.minusDays(1))
        val repository = FakeCycleRepository().apply { periods.value = listOf(first, second, latest) }
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            assertEquals(29, viewModel.state.value.hero.averageLength)
            assertTrue(viewModel.state.value.hero.ongoing)
            viewModel.editPeriod(latest.id)
            viewModel.deletePeriodDraft()
            runCurrent()

            val deleted = repository.periods.value.single { it.id == latest.id }
            assertTrue(deleted.deletedAt != null)
            assertEquals(deleted.deletedAt, deleted.updatedAt)
            assertEquals(latest.start, deleted.start)
            assertEquals(latest.pairId, deleted.pairId)
            assertEquals(listOf(second.id, first.id), viewModel.state.value.periods.map { it.id })
            assertEquals(listOf(28), viewModel.state.value.chart.lengths)
            assertEquals(28, viewModel.state.value.hero.averageLength)
            assertEquals(today.minusDays(3), viewModel.state.value.hero.expectedStart)
            assertTrue(viewModel.state.value.hero.expectedDatePassed)
            assertFalse(viewModel.state.value.hero.isLate)
            assertFalse(viewModel.state.value.hero.ongoing)
            assertNull(viewModel.state.value.sheet)
            assertEquals(1, repository.savedPeriods.size)
            assertTrue(repository.days.value.isEmpty())
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `legacy edits retain the first day UUID and replace old known dates`() = runTest(dispatcher) {
        val start = Dates.today().minusDays(10)
        val legacy = legacyDays(start, 5)
        val repository = FakeCycleRepository().apply { days.value = legacy }
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            assertNull(viewModel.state.value.periods.single().endInclusive)
            assertEquals(0, viewModel.state.value.hero.periodLength)
            viewModel.editPeriod(legacy.first().id)
            viewModel.updatePeriodDraft { it.copy(endInclusive = start.plusDays(2).toString(), ongoing = false) }
            viewModel.savePeriodDraft()
            runCurrent()

            val saved = repository.periods.value.single()
            assertEquals(legacy.first().id, saved.id)
            assertEquals(start.plusDays(2), saved.endInclusive)
            assertEquals(3, viewModel.state.value.hero.periodLength)
            assertEquals(listOf(saved), viewModel.state.value.periods)
            assertEquals(legacy, repository.days.value)
            assertTrue(repository.savedDays.isEmpty())
            viewModel.showMonth(start.plusDays(4))
            runCurrent()
            assertFalse(viewModel.state.value.marks.getValue(start.plusDays(4)).period)
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `legacy deletion persists its UUID tombstone without resurrecting unchanged day records`() = runTest(dispatcher) {
        val start = Dates.today().minusDays(10)
        val legacy = legacyDays(start, 5)
        val repository = FakeCycleRepository().apply { days.value = legacy }
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            viewModel.editPeriod(legacy.first().id)
            viewModel.deletePeriodDraft()
            runCurrent()

            assertEquals(legacy.first().id, repository.periods.value.single().id)
            assertTrue(repository.periods.value.single().deletedAt != null)
            assertEquals(legacy, repository.days.value)
            assertTrue(repository.savedDays.isEmpty())
            assertTrue(viewModel.state.value.periods.isEmpty())
            assertTrue(viewModel.state.value.isEmpty)
            assertEquals(0, viewModel.state.value.hero.averageLength)
            assertFalse(viewModel.state.value.hero.ongoing)
            viewModel.showMonth(start)
            runCurrent()
            assertFalse(viewModel.state.value.marks.values.any { it.period })
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `fast repeated start taps during a suspended save create exactly one record`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val repository = FakeCycleRepository().apply { periodSaveGate = gate }
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            repeat(3) { viewModel.startPeriodToday() }
            runCurrent()
            assertEquals(1, repository.periodSaveAttempts)
            assertTrue(repository.periods.value.isEmpty())

            repeat(3) { viewModel.startPeriodToday() }
            runCurrent()
            assertEquals(1, repository.periodSaveAttempts)
            gate.complete(Unit)
            runCurrent()

            assertEquals(1, repository.savedPeriods.size)
            assertEquals(1, repository.periods.value.size)
            assertEquals(repository.savedPeriods.single().id, viewModel.state.value.periods.single().id)
            assertNull(viewModel.state.value.sheet)
            assertTrue(repository.days.value.isEmpty())
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `future period dates are rejected without losing the draft or writing facts`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            val tomorrow = Dates.today().plusDays(1)
            viewModel.startPeriodAt(Dates.startOfDay(tomorrow))
            val futureStart = assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft
            viewModel.savePeriodDraft()
            runCurrent()

            assertEquals(R.string.cycle_error_future, viewModel.state.value.error)
            assertEquals(futureStart, assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft)
            assertEquals(0, repository.periodSaveAttempts)
            viewModel.updatePeriodDraft {
                it.copy(start = Dates.today().minusDays(2).toString(), endInclusive = tomorrow.toString(), ongoing = false)
            }
            val futureEnd = assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft
            viewModel.savePeriodDraft()
            runCurrent()

            assertEquals(R.string.cycle_error_future, viewModel.state.value.error)
            assertEquals(futureEnd, assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft)
            assertEquals(0, repository.periodSaveAttempts)
            assertTrue(repository.periods.value.isEmpty())
            assertTrue(repository.days.value.isEmpty())
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `malformed dates and an end before start retain the period draft`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            viewModel.openNewPeriod()
            viewModel.updatePeriodDraft { it.copy(start = "2026-02-30", endInclusive = "", ongoing = false) }
            val malformed = assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft
            viewModel.savePeriodDraft()
            runCurrent()
            assertEquals(R.string.cycle_error_dates, viewModel.state.value.error)
            assertEquals(malformed, assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft)

            viewModel.updatePeriodDraft {
                it.copy(start = Dates.today().toString(), endInclusive = Dates.today().minusDays(1).toString())
            }
            val reversed = assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft
            viewModel.savePeriodDraft()
            runCurrent()

            assertEquals(R.string.cycle_error_dates, viewModel.state.value.error)
            assertEquals(reversed, assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft)
            assertEquals(0, repository.periodSaveAttempts)
            assertTrue(repository.periods.value.isEmpty())
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `an overlap on an inclusive boundary keeps the draft and leaves repository untouched`() = runTest(dispatcher) {
        val start = Dates.today().minusDays(10)
        val existing = period("existing", start, start.plusDays(4))
        val repository = FakeCycleRepository().apply { periods.value = listOf(existing) }
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            viewModel.startPeriodAt(Dates.startOfDay(start.plusDays(4)))
            viewModel.updatePeriodDraft { it.copy(endInclusive = start.plusDays(6).toString(), ongoing = false) }
            val expected = assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft
            viewModel.savePeriodDraft()
            runCurrent()

            assertEquals(R.string.cycle_error_overlap, viewModel.state.value.error)
            assertEquals(expected, assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft)
            assertEquals(listOf(existing), repository.periods.value)
            assertEquals(0, repository.periodSaveAttempts)

            viewModel.updatePeriodDraft { it.copy(start = start.plusDays(5).toString()) }
            viewModel.savePeriodDraft()
            runCurrent()
            assertEquals(2, repository.periods.value.size)
            assertEquals(1, repository.savedPeriods.size)
            assertNull(viewModel.state.value.sheet)
            assertNull(viewModel.state.value.error)
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `legacy known days block overlapping new periods even when their duration is unknown`() = runTest(dispatcher) {
        val start = Dates.today().minusDays(10)
        val legacy = legacyDays(start, 5)
        val repository = FakeCycleRepository().apply { days.value = legacy }
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            viewModel.startPeriodAt(Dates.startOfDay(start.plusDays(3)))
            val expected = assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft
            viewModel.savePeriodDraft()
            runCurrent()

            assertEquals(R.string.cycle_error_overlap, viewModel.state.value.error)
            assertEquals(expected, assertIs<CycleSheet.PeriodEdit>(viewModel.state.value.sheet).draft)
            assertEquals(0, repository.periodSaveAttempts)
            assertEquals(legacy, repository.days.value)
            assertTrue(repository.periods.value.isEmpty())
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `empty local forecast settings override legacy defaults and keep settings identity`() = runTest(dispatcher) {
        val today = Dates.today()
        val legacySettings = CycleSettings("settings-stable", "pair-real", 35, 7, updatedAt = 1L)
        val repository = FakeCycleRepository().apply {
            settings.value = legacySettings
            periods.value = listOf(period("open", today.minusDays(2)))
        }
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            assertEquals(35, viewModel.state.value.hero.averageLength)
            viewModel.openSettings()
            assertEquals(CycleSettingsDraft("35", "7"), assertIs<CycleSheet.Settings>(viewModel.state.value.sheet).draft)
            viewModel.updateSettingsDraft { it.copy(cycleLength = "", periodLength = "") }
            viewModel.saveSettingsDraft()
            runCurrent()

            val local = repository.forecastSettings.value!!
            assertEquals(legacySettings.id, local.id)
            assertEquals("pair-real", local.pairId)
            assertEquals(0, local.cycleLength)
            assertEquals(0, local.periodLength)
            assertEquals(1, repository.savedForecastSettings.size)
            assertTrue(repository.savedSettings.isEmpty())
            assertEquals(legacySettings, repository.settings.value)
            assertEquals(0, viewModel.state.value.hero.averageLength)
            assertEquals(0, viewModel.state.value.hero.periodLength)
            assertEquals(CycleEstimateSource.NONE, viewModel.state.value.hero.estimateSource)
            assertNull(viewModel.state.value.hero.expectedStart)
            assertNull(viewModel.state.value.hero.ovulationDate)
            assertNull(viewModel.state.value.sheet)

            viewModel.openSettings()
            assertEquals(CycleSettingsDraft(), assertIs<CycleSheet.Settings>(viewModel.state.value.sheet).draft)
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `local forecast overrides retain their UUID when positive values are changed`() = runTest(dispatcher) {
        val local = CycleSettings("local-stable", "pair-real", 0, 0, updatedAt = 1L)
        val repository = FakeCycleRepository().apply {
            forecastSettings.value = local
            periods.value = listOf(period("open", Dates.today().minusDays(1)))
        }
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            viewModel.openSettings()
            viewModel.updateSettingsDraft { it.copy(cycleLength = "31", periodLength = "6") }
            viewModel.saveSettingsDraft()
            runCurrent()

            assertEquals(local.id, repository.savedForecastSettings.single().id)
            assertEquals(31, repository.forecastSettings.value!!.cycleLength)
            assertEquals(6, repository.forecastSettings.value!!.periodLength)
            assertEquals(31, viewModel.state.value.hero.averageLength)
            assertEquals(CycleEstimateSource.SETTINGS, viewModel.state.value.hero.estimateSource)
            assertEquals(Dates.today().plusDays(30), viewModel.state.value.hero.expectedStart)
            assertTrue(repository.savedSettings.isEmpty())
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `forecast marks actual period marks and selected dates remain distinct`() = runTest(dispatcher) {
        val today = Dates.today()
        val actualStart = today.minusDays(10)
        val expectedStart = today.plusDays(5)
        val repository = FakeCycleRepository().apply {
            periods.value = listOf(period("actual", actualStart, actualStart.plusDays(2)))
            forecastSettings.value = CycleSettings("local", "pair-real", 15, 9, updatedAt = 1L)
        }
        val viewModel = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            viewModel.openDay(actualStart)
            viewModel.showMonth(actualStart)
            runCurrent()

            val actual = viewModel.state.value.marks.getValue(actualStart)
            assertTrue(actual.period)
            assertTrue(actual.hasRecord)
            assertTrue(actual.isSelected)
            assertFalse(actual.forecast)
            assertFalse(actual.ovulation)

            viewModel.dismissSheet()
            viewModel.openDay(expectedStart)
            viewModel.showMonth(expectedStart)
            runCurrent()
            val forecast = viewModel.state.value.marks.getValue(expectedStart)
            assertTrue(forecast.forecast)
            assertTrue(forecast.isSelected)
            assertFalse(forecast.period)
            assertFalse(forecast.hasRecord)
            assertFalse(forecast.ovulation)
            assertFalse(forecast.fertile)
            assertFalse(assertIs<CycleSheet.Day>(viewModel.state.value.sheet).draft.hasRecord)
            viewModel.showMonth(expectedStart.plusDays(2))
            runCurrent()
            assertTrue(viewModel.state.value.marks.getValue(expectedStart.plusDays(2)).forecast)
            viewModel.showMonth(expectedStart.plusDays(3))
            runCurrent()
            assertFalse(viewModel.state.value.marks.getValue(expectedStart.plusDays(3)).forecast)
            assertEquals(1, repository.periods.value.size)
            assertTrue(repository.savedPeriods.isEmpty())
            assertTrue(repository.days.value.isEmpty())
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun `period draft restores identity dates and ongoing flag before saving`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val savedState = SavedStateHandle()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        val expected: CyclePeriodDraft
        try {
            runCurrent()
            val start = Dates.today().minusDays(20)
            original.startPeriodAt(Dates.startOfDay(start))
            original.updatePeriodDraft { it.copy(endInclusive = start.plusDays(4).toString(), ongoing = false) }
            expected = assertIs<CycleSheet.PeriodEdit>(original.state.value.sheet).draft
            assertTrue(repository.savedPeriods.isEmpty())
        } finally {
            original.viewModelScope.cancel()
        }

        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        try {
            runCurrent()
            assertEquals(expected, assertIs<CycleSheet.PeriodEdit>(restored.state.value.sheet).draft)
            restored.savePeriodDraft()
            runCurrent()
            assertEquals(expected.id, repository.savedPeriods.single().id)
            assertEquals(LocalDate.parse(expected.endInclusive), repository.savedPeriods.single().endInclusive)
            assertNull(restored.state.value.sheet)
        } finally {
            restored.viewModelScope.cancel()
        }
    }

    @Test
    fun `forecast settings draft restores both fields without implicit writes`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val savedState = SavedStateHandle()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        try {
            runCurrent()
            original.openSettings()
            original.updateSettingsDraft { it.copy(cycleLength = "32", periodLength = "") }
        } finally {
            original.viewModelScope.cancel()
        }

        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        try {
            runCurrent()
            assertEquals(CycleSettingsDraft("32", ""), assertIs<CycleSheet.Settings>(restored.state.value.sheet).draft)
            assertTrue(repository.savedForecastSettings.isEmpty())
            restored.saveSettingsDraft()
            runCurrent()

            assertEquals(32, repository.forecastSettings.value!!.cycleLength)
            assertEquals(0, repository.forecastSettings.value!!.periodLength)
            assertNull(restored.state.value.sheet)
            assertTrue(repository.savedSettings.isEmpty())
        } finally {
            restored.viewModelScope.cancel()
        }
    }

    @Test
    fun `invalid forecast settings retain their draft and error across recreation`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val savedState = SavedStateHandle()
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        try {
            runCurrent()
            original.openSettings()
            original.updateSettingsDraft { it.copy(cycleLength = "0", periodLength = "not a number") }
            original.saveSettingsDraft()
            runCurrent()

            assertEquals(R.string.cycle_error_dates, original.state.value.error)
            assertTrue(repository.savedForecastSettings.isEmpty())
        } finally {
            original.viewModelScope.cancel()
        }

        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        try {
            runCurrent()
            assertEquals(CycleSettingsDraft("0", "not a number"), assertIs<CycleSheet.Settings>(restored.state.value.sheet).draft)
            assertEquals(R.string.cycle_error_dates, restored.state.value.error)
            restored.dismissSheet()
            assertTrue(repository.savedForecastSettings.isEmpty())
        } finally {
            restored.viewModelScope.cancel()
        }
    }

    @Test
    fun `restored period edit waits for periods before overwriting the same record`() = runTest(dispatcher) {
        val initial = period("existing", Dates.today().minusDays(10)).copy(updatedAt = 9_000_000_000_000L)
        val savedState = SavedStateHandle()
        val repository = FakeCycleRepository().apply { periods.value = listOf(initial) }
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        try {
            runCurrent()
            original.editPeriod(initial.id)
            original.updatePeriodDraft { it.copy(endInclusive = initial.start.plusDays(4).toString(), ongoing = false) }
        } finally {
            original.viewModelScope.cancel()
        }

        val gate = CompletableDeferred<Unit>()
        repository.initialPeriodsEmission = gate
        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        try {
            runCurrent()
            restored.savePeriodDraft()
            runCurrent()
            assertEquals(R.string.cycle_error_loading, restored.state.value.error)
            assertTrue(repository.savedPeriods.isEmpty())
            assertEquals(initial.id, assertIs<CycleSheet.PeriodEdit>(restored.state.value.sheet).draft.id)

            gate.complete(Unit)
            runCurrent()
            restored.savePeriodDraft()
            runCurrent()

            assertEquals(initial.id, repository.savedPeriods.single().id)
            assertEquals(initial.updatedAt + 1, repository.savedPeriods.single().updatedAt)
            assertEquals(initial.start.plusDays(4), repository.periods.value.single().endInclusive)
            assertNull(restored.state.value.sheet)
        } finally {
            restored.viewModelScope.cancel()
        }
    }

    @Test
    fun `restored period edit cannot resurrect a record deleted while the editor was closed`() = runTest(dispatcher) {
        val initial = period("existing", Dates.today().minusDays(10))
        val savedState = SavedStateHandle()
        val repository = FakeCycleRepository().apply { periods.value = listOf(initial) }
        val original = CycleViewModel(repository, FakePairRepository(), savedState)
        val expected: CyclePeriodDraft
        try {
            runCurrent()
            original.editPeriod(initial.id)
            original.updatePeriodDraft { it.copy(endInclusive = initial.start.plusDays(4).toString(), ongoing = false) }
            expected = assertIs<CycleSheet.PeriodEdit>(original.state.value.sheet).draft
        } finally {
            original.viewModelScope.cancel()
        }

        val tombstone = initial.copy(updatedAt = 2L, deletedAt = 2L)
        repository.periods.value = listOf(tombstone)
        val restored = CycleViewModel(repository, FakePairRepository(), savedState.recreated())
        try {
            runCurrent()
            restored.savePeriodDraft()
            runCurrent()

            assertEquals(R.string.cycle_error_missing, restored.state.value.error)
            assertEquals(expected, assertIs<CycleSheet.PeriodEdit>(restored.state.value.sheet).draft)
            assertEquals(listOf(tombstone), repository.periods.value)
            assertTrue(repository.savedPeriods.isEmpty())
        } finally {
            restored.viewModelScope.cancel()
        }
    }

    private fun period(id: String, start: LocalDate, endInclusive: LocalDate? = null) =
        CyclePeriod(id, "pair-real", start, endInclusive, updatedAt = 1L)

    private fun legacyDays(start: LocalDate, length: Int): List<CycleDay> = (0 until length).map { offset ->
        CycleDay("legacy-$offset", "pair-real", Dates.startOfDay(start.plusDays(offset)), period = true, updatedAt = 1L)
    }

    private fun CycleViewModel.showMonth(date: LocalDate) {
        val current = state.value.month
        val delta = (date.year - current.year) * 12 + date.monthNumber - current.monthNumber
        if (delta >= 0) repeat(delta) { nextMonth() } else repeat(-delta) { previousMonth() }
    }

    @Test
    fun `nested period cancel and save return to full day draft across recreation`() = runTest(dispatcher) {
        val repository = FakeCycleRepository()
        val date = Dates.today().minusDays(3)
        val handle = SavedStateHandle()
        val original = CycleViewModel(repository, FakePairRepository(), handle)
        val expected = try {
            runCurrent()
            original.openDay(date)
            original.updateDraft { it.copy(note = "draft", symptoms = setOf("cramps"), weight = "61,5") }
            val day = assertIs<CycleSheet.Day>(original.state.value.sheet)
            assertEquals(date, day.draft.date)
            original.startPeriodAt(Dates.startOfDay(date))
            original.updatePeriodDraft { it.copy(ongoing = false, endInclusive = date.toString()) }
            day
        } finally {
            original.viewModelScope.cancel()
        }
        val restoredHandle = handle.recreated()
        val vm = CycleViewModel(repository, FakePairRepository(), restoredHandle)
        try {
            runCurrent()
            val draft = assertIs<CycleSheet.PeriodEdit>(vm.state.value.sheet).draft
            assertEquals(date.toString(), draft.start)
            assertEquals(date.toString(), draft.endInclusive)
            assertFalse(draft.ongoing)
            vm.savePeriodDraft()
            runCurrent()
            assertNull(vm.state.value.error)
            assertEquals(expected, vm.state.value.sheet)
            val saved = repository.savedPeriods.single()
            assertEquals("pair-real", saved.pairId)
            assertEquals(draft.id, saved.id)
            assertEquals(date, saved.start)
            assertEquals(date, saved.endInclusive)
            vm.editPeriod(saved.id)
            assertIs<CycleSheet.PeriodEdit>(vm.state.value.sheet)
            vm.dismissSheet()
            runCurrent()
            assertEquals(expected, vm.state.value.sheet)
            assertEquals(1, repository.savedPeriods.size)
            assertTrue(repository.savedDays.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
        }
        val again = CycleViewModel(repository, FakePairRepository(), restoredHandle.recreated())
        try {
            runCurrent()
            assertEquals(expected, again.state.value.sheet)
        } finally {
            again.viewModelScope.cancel()
        }
    }

    @Test
    fun `day edit and clear advance future timestamps`() = runTest(dispatcher) {
        val date = Dates.today()
        val day = CycleDay("id", "pair-real", Dates.startOfDay(date), note = "old", updatedAt = 9_000_000_000_000L)
        val repository = FakeCycleRepository().apply { days.value = listOf(day) }
        val vm = CycleViewModel(repository, FakePairRepository())
        try {
            runCurrent()
            vm.openDay(date)
            val draft = assertIs<CycleSheet.Day>(vm.state.value.sheet).draft
            assertEquals(day.id, draft.id)
            assertEquals(date, draft.date)
            assertEquals(day.note, draft.note)
            vm.updateDraft { it.copy(note = "new") }
            vm.saveDraft()
            runCurrent()
            assertNull(vm.state.value.error)
            assertNull(vm.state.value.sheet)
            val edited = day.copy(note = "new", updatedAt = day.updatedAt + 1)
            assertEquals(edited, repository.savedDays.single())
            vm.openDay(date)
            assertEquals(edited.note, assertIs<CycleSheet.Day>(vm.state.value.sheet).draft.note)
            vm.clearDay()
            runCurrent()
            assertNull(vm.state.value.error)
            assertNull(vm.state.value.sheet)
            val deleted = edited.copy(updatedAt = day.updatedAt + 2, deletedAt = day.updatedAt + 2)
            assertEquals(listOf(edited, deleted), repository.savedDays)
            assertEquals(deleted, repository.days.value.single())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private class FakeCycleRepository : CycleRepository {
        var failSave = false
        var initialEmission: CompletableDeferred<Unit>? = null
        var initialPeriodsEmission: CompletableDeferred<Unit>? = null
        var periodSaveGate: CompletableDeferred<Unit>? = null
        var periodSaveAttempts = 0
        val savedDays = mutableListOf<CycleDay>()
        val savedPeriods = mutableListOf<CyclePeriod>()
        val savedSettings = mutableListOf<CycleSettings>()
        val savedForecastSettings = mutableListOf<CycleSettings>()
        val days = MutableStateFlow<List<CycleDay>>(emptyList())
        val periods = MutableStateFlow<List<CyclePeriod>>(emptyList())
        val settings = MutableStateFlow<CycleSettings?>(null)
        val forecastSettings = MutableStateFlow<CycleSettings?>(null)
        override fun observeDays(): Flow<List<CycleDay>> = flow {
            initialEmission?.await()
            emitAll(days.map { records ->
                records.filter { it.pairId == "pair-real" && it.deletedAt == null }
            })
        }
        override fun observeDaysIncludingDeleted(): Flow<List<CycleDay>> = days
        override fun observePeriods(): Flow<List<CyclePeriod>> = flow {
            initialPeriodsEmission?.await()
            emitAll(periods)
        }
        override fun observeSettings(): Flow<CycleSettings?> = settings
        override fun observeForecastSettings(): Flow<CycleSettings?> = combine(forecastSettings, settings) { local, legacy ->
            local ?: legacy
        }
        override fun observeSettingsIncludingDeleted(): Flow<List<CycleSettings>> = settings.map { listOfNotNull(it) }
        override suspend fun saveDay(day: CycleDay) {
            check(!failSave) { "disk full" }
            savedDays += day
            days.value = days.value.filterNot { it.id == day.id } + day
        }
        override suspend fun savePeriod(period: CyclePeriod) {
            periodSaveAttempts++
            check(!failSave) { "disk full" }
            periodSaveGate?.await()
            savedPeriods += period
            periods.value = periods.value.filterNot { it.id == period.id } + period
        }
        override suspend fun saveSettings(settings: CycleSettings) {
            check(!failSave) { "disk full" }
            savedSettings += settings
            this.settings.value = settings
        }
        override suspend fun saveForecastSettings(settings: CycleSettings) {
            check(!failSave) { "disk full" }
            savedForecastSettings += settings
            forecastSettings.value = settings
        }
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
