package app.vdvoem.feature.calendar

import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.plusDays
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `restored edit stays loading until repositories emit then resolves outside the active filter`() = runTest(dispatcher) {
        val events = FakeCalendarRepository()
        val pairs = FakePairRepository()
        val viewModel = CalendarViewModel(events, pairs)
        backgroundScope.launch(dispatcher) { viewModel.state.collect() }
        viewModel.setFilter(CalendarFilter.TODAY)
        runCurrent()
        assertEquals(
            CalendarEditor.Loading,
            calendarEditor(open = true, editingId = "event-id", state = viewModel.state.value)
        )

        val date = Dates.today().plusDays(5)
        val event = CalendarEvent("event-id", "pair-id", "Годовщина", Dates.startOfDay(date))
        events.publish(listOf(event))
        runCurrent()
        assertTrue(viewModel.state.value.loading)

        pairs.publish(Pair("pair-id", "Я", "Партнёр", 0L))
        runCurrent()
        val state = viewModel.state.value
        assertFalse(state.loading)
        assertTrue(state.events.isEmpty())
        val restored = calendarEditor(open = true, editingId = event.id, state = state)
        assertTrue(restored is CalendarEditor.Ready)
        assertEquals(event.id, (restored as CalendarEditor.Ready).editingId)
        assertEquals(event.title, restored.event?.title)

        events.publish(emptyList())
        runCurrent()
        assertEquals(
            CalendarEditor.Missing,
            calendarEditor(open = true, editingId = event.id, state = viewModel.state.value)
        )
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `first calendar save uses the stable local pair instead of the local placeholder`() = runTest(dispatcher) {
        val events = FakeCalendarRepository()
        val pairs = FakePairRepository()
        val viewModel = CalendarViewModel(events, pairs)
        val date = Dates.startOfDay(Dates.today())

        viewModel.saveEvent(null, "Первая встреча", date, annual = true)
        runCurrent()

        val pairId = requireNotNull(pairs.current()).id
        assertNotEquals("local", pairId)
        assertTrue(pairId.isNotBlank())
        assertEquals(pairId, events.saved.single().pairId)
        val eventId = events.saved.single().id

        viewModel.saveEvent(eventId, "Годовщина встречи", date, annual = true)
        runCurrent()
        assertEquals(1, events.saved.size)
        assertEquals(eventId, events.saved.single().id)
        assertEquals(pairId, events.saved.single().pairId)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `today updates at local midnight and after resume without repository emissions`() = runTest(dispatcher) {
        val date = Dates.startOfDay(LocalDate(2030, 1, 1))
        var clock = date - 3_600_000L - 100L
        val events = FakeCalendarRepository().apply { publish(listOf(CalendarEvent("e", "p", "День", date))) }
        val pairs = FakePairRepository().apply { publish(Pair("p", "Я", "Ты", 0L)) }
        val vm = CalendarViewModel(events, pairs, now = { clock + testScheduler.currentTime }, zone = { TimeZone.of("UTC+01:00") })
        vm.setFilter(CalendarFilter.TODAY)
        backgroundScope.launch(dispatcher) { vm.state.collect() }
        runCurrent()
        assertEquals(1L, vm.state.value.next?.daysLeft)
        assertTrue(vm.state.value.events.isEmpty())
        advanceTimeBy(100L)
        runCurrent()
        assertEquals(0L, vm.state.value.events.single().daysLeft)
        clock += 86_400_000L
        vm.refreshDate()
        runCurrent()
        assertTrue(vm.state.value.events.isEmpty())
        assertEquals(-1L, vm.state.value.editableEvents.single().daysLeft)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `edit advances future timestamp and stale editor cannot restore deleted event`() = runTest(dispatcher) {
        val events = FakeCalendarRepository()
        val vm = CalendarViewModel(events, FakePairRepository(), now = { 10L })
        events.publish(listOf(CalendarEvent("e", "p", "До", 0L, updatedAt = 50L)))
        vm.saveEvent("e", "После", 0L, false)
        runCurrent()
        assertEquals(51L, events.saved.single().updatedAt)
        events.publish(emptyList())
        vm.saveEvent("e", "После удаления", 0L, false)
        runCurrent()
        assertTrue(events.saved.isEmpty())
        vm.viewModelScope.cancel()
    }

    private class FakeCalendarRepository : CalendarRepository {
        private val emissions = MutableSharedFlow<List<CalendarEvent>>(replay = 1)
        var saved: List<CalendarEvent> = emptyList()
            private set

        fun publish(events: List<CalendarEvent>) {
            saved = events
            check(emissions.tryEmit(events))
        }

        override fun observeEvents(): Flow<List<CalendarEvent>> = emissions
        override fun observeEventsIncludingDeleted(): Flow<List<CalendarEvent>> = emissions
        override suspend fun upsert(event: CalendarEvent) {
            publish(saved.filterNot { it.id == event.id } + event)
        }
        override suspend fun delete(id: String) {
            publish(saved.filterNot { it.id == id })
        }
    }

    private class FakePairRepository : PairRepository {
        private val emissions = MutableSharedFlow<Pair?>(replay = 1)
        private var pair: Pair? = null

        fun publish(value: Pair?) {
            pair = value
            check(emissions.tryEmit(value))
        }

        override fun observe(): Flow<Pair?> = emissions
        override suspend fun current(): Pair? = pair
        override suspend fun save(pair: Pair) = publish(pair)
    }
}
