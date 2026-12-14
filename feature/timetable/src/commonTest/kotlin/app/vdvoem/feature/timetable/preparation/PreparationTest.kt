package app.vdvoem.feature.timetable.preparation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val alice = PreferenceAccess("a", "pair", true)
private val bob = PreferenceAccess("b", "pair", true)
private val exam = PlanDetails("Экзамен", "Математика", LocalDate(2027, 6, 1))

private class MemoryEntries : PairEntryRepository {
    val feed = MutableStateFlow(PairFeed(alice, emptyList()))
    var accept = true

    override fun observe(vararg kinds: String) = feed.map { source ->
        source.copy(entries = source.entries.filter { it.kind in kinds })
    }

    override suspend fun save(
        kind: String, id: String, payload: String, shared: Boolean, access: PreferenceAccess, parentId: String
    ): Boolean {
        val source = feed.value
        if (!accept || access != source.access) return false
        val old = source.entries.firstOrNull { it.id == id }
        val version = (old?.version ?: 0L) + 1
        val entry = PairEntry(id, kind, payload, old?.ownerDeviceId ?: access.ownerDeviceId, access.pairId,
            shared, version, version, parentId)
        feed.value = source.copy(entries = source.entries.filterNot { it.id == id } + entry)
        return true
    }

    override suspend fun remove(id: String, access: PreferenceAccess): Boolean {
        if (!accept || access != feed.value.access) return false
        feed.value = feed.value.copy(entries = feed.value.entries.filterNot { it.id == id || it.parentId == id })
        return true
    }
}

class PreparationRepositoryTest {
    @Test
    fun preparationLinksSupportInternationalHostsAndRequireAnAddress() {
        assertTrue(validPreparationLink("https://пример.рф/тема#1"))
        assertFalse(validPreparationLink(""))
        assertFalse(validPreparationLink("https://example.org/a\\b"))
    }

    private val entries = MemoryEntries()
    private val repository = PreparationRepository(entries)
    private val planId = randomUuid()
    private suspend fun plan() = repository.observe().first().plans.single()

    @Test
    fun bothCanEditAndPartnerAssignmentsSurviveRoundTrip() = runTest {
        val local = PreferenceAccess("a")
        entries.feed.value = PairFeed(local, emptyList())
        assertTrue(repository.savePlan(local, planId, exam))
        val topicId = randomUuid()
        assertTrue(repository.saveTopic(local, plan(), topicId, TopicDetails("Функции").assign(Assignment.PARTNER)))
        val rows = entries.feed.value.entries
        assertTrue(rows.all { it.shared && Json.parseToJsonElement(it.payload) is JsonObject })
        assertEquals(planId, rows.single { it.kind == "topic" }.parentId)
        entries.feed.value = PairFeed(bob, rows.map { it.copy(pairId = bob.pairId) })
        val fromBob = plan()
        val topic = fromBob.topics.single()
        assertEquals(Assignment.ME, topic.details.assignment)
        assertTrue(repository.savePlan(bob, planId, exam.copy(title = "Зачёт")))
        assertTrue(repository.saveTopic(bob, fromBob, topic.id, topic.details.copy(mine = TopicStatus.DONE)))
        assertTrue(repository.saveTopic(bob, fromBob, randomUuid(), TopicDetails("Ряды").assign(Assignment.PARTNER)))
        entries.feed.value = entries.feed.value.copy(access = alice)
        val original = plan()
        assertEquals("Зачёт", original.details.title)
        assertEquals(TopicStatus.DONE, original.topic(topicId)?.details?.partner)
        assertEquals(PreparationProgress(0, 1), original.mine)
        assertEquals(PreparationProgress(1, 1), original.partner)
        assertEquals(1, original.overall.remaining)
    }

    @Test
    fun sharedTopicCountsOnceAndRequiresBothPeopleToFinish() = runTest {
        repository.savePlan(alice, planId, exam)
        val initial = plan()
        assertEquals(0f, initial.overall.fraction)
        val shared = TopicDetails("Общая", TopicStatus.DONE, TopicStatus.NOT_STARTED)
        val id = randomUuid()
        repository.saveTopic(alice, initial, id, shared)
        repository.saveTopic(alice, initial, randomUuid(), TopicDetails("Моя", TopicStatus.DONE, null))
        repository.saveTopic(alice, initial, randomUuid(), TopicDetails("Другая", null, TopicStatus.STUDYING))
        val mixed = plan()
        assertEquals(TopicStatus.STUDYING, mixed.topic(id)?.details?.status)
        assertEquals(PreparationProgress(1, 3), mixed.overall)
        assertEquals(PreparationProgress(2, 2), mixed.mine)
        assertEquals(PreparationProgress(0, 2), mixed.partner)
        repository.saveTopic(alice, mixed, id, shared.copy(partner = TopicStatus.DONE))
        assertEquals(PreparationProgress(2, 3), plan().overall)
        repository.saveTopic(alice, mixed, id, shared.assign(Assignment.ME))
        assertEquals(PreparationProgress(0, 1), plan().partner)
        assertEquals(PreparationProgress(2, 2), plan().mine)
    }

    @Test
    fun acceptsOtherEventsAndFiltersInvalidPrivateAndOrphanedRecords() = runTest {
        val event = exam.copy(subject = "", exam = false, title = "Поездка", links = listOf("https://example.org/route"))
        assertFalse(repository.savePlan(alice, planId, exam.copy(subject = " ")))
        assertFalse(repository.savePlan(alice, planId, event.copy(links = listOf("file:///doc"))))
        assertTrue(repository.savePlan(alice, planId, event))
        val planRow = entries.feed.value.entries.single()
        assertFalse(repository.saveTopic(alice, plan(), randomUuid(), TopicDetails(" ")))
        assertFalse(repository.saveTopic(alice, plan(), randomUuid(), TopicDetails("No one", null, null)))
        val links = preparationLinks(" https://example.org/1?q=text\n\nhttp://example.org\nhttp://example.org ")
        assertEquals(2, links.size)
        assertTrue(repository.saveTopic(alice, plan(), randomUuid(), TopicDetails("Маршрут", links = links)))
        val topicRow = entries.feed.value.entries.single { it.kind == "topic" }
        entries.feed.value = PairFeed(alice, listOf(
            planRow, planRow.copy(id = randomUuid(), shared = false), planRow.copy(id = randomUuid(), payload = "[]"),
            topicRow, topicRow.copy(id = randomUuid(), payload = "{}"), topicRow.copy(id = randomUuid(), shared = false),
            topicRow.copy(id = randomUuid(), parentId = randomUuid())
        ))
        assertEquals(event, plan().details)
        assertEquals(links, plan().topics.single().details.links)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PreparationViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val entries = MemoryEntries()
    private val repository = PreparationRepository(entries)
    private val handle = SavedStateHandle()
    private lateinit var vm: PreparationViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        vm = PreparationViewModel(repository, handle)
    }

    @AfterTest
    fun tearDown() {
        vm.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    private fun save(draft: PreparationDraft) {
        vm.act(PreparationAction.Edit(draft))
        vm.act(PreparationAction.Save)
    }

    private val planDraft = PreparationDraft.Plan(title = exam.title, subject = exam.subject, date = exam.date)

    @Test
    fun commentsStatusesEditsCompletionAndDeletionPersistAcrossVisits() = runTest(dispatcher) {
        runCurrent()
        save(planDraft)
        runCurrent()
        val topicDraft = PreparationDraft.Topic(title = "Дроби")
        save(topicDraft)
        runCurrent()
        vm.act(PreparationAction.Status(true, TopicStatus.DONE))
        runCurrent()
        val comment = PreparationDraft.Comment(text = "Страница 8")
        save(comment)
        runCurrent()
        val topic = requireNotNull(vm.state.value.topic)
        assertEquals(TopicComment(comment.id, "a", "Страница 8"), topic.details.comments.single())
        save(comment.copy(version = topic.version, text = "Страница 9"))
        runCurrent()
        save(requireNotNull(vm.state.value.topic).draft().copy(title = "Доли", assignment = Assignment.ME))
        runCurrent()
        val edited = requireNotNull(vm.state.value.topic)
        assertEquals(topicDraft.id, edited.id)
        assertEquals("Доли", edited.details.title)
        assertEquals(TopicStatus.DONE, edited.details.status)
        assertEquals("Страница 9", edited.details.comments.single().text)
        vm.act(PreparationAction.Edit(comment.copy(version = edited.version)))
        vm.act(PreparationAction.Delete)
        runCurrent()
        assertTrue(requireNotNull(vm.state.value.topic).details.comments.isEmpty())
        vm.act(PreparationAction.Open(planDraft.id))
        vm.act(PreparationAction.ToggleCompleted)
        runCurrent()
        assertTrue(requireNotNull(vm.state.value.plan).details.completed)
        vm.act(PreparationAction.ToggleCompleted)
        runCurrent()
        assertFalse(requireNotNull(vm.state.value.plan).details.completed)
        vm.act(PreparationAction.Open(planDraft.id, topicDraft.id))
        vm.act(PreparationAction.Edit(requireNotNull(vm.state.value.topic).draft()))
        vm.act(PreparationAction.Delete)
        runCurrent()
        assertTrue(requireNotNull(vm.state.value.plan).topics.isEmpty())
        vm.act(PreparationAction.Edit(requireNotNull(vm.state.value.plan).draft()))
        vm.act(PreparationAction.Delete)
        runCurrent()
        assertTrue(entries.feed.value.entries.isEmpty())
        assertNull(vm.state.value.plan)
    }

    @Test
    fun failedSaveRestoresDraftWithSameIdAndSwitchingPairDropsIt() = runTest(dispatcher) {
        runCurrent()
        entries.accept = false
        save(planDraft)
        runCurrent()
        assertEquals(PreparationError.SAVE, vm.state.value.error)
        vm.viewModelScope.cancel()
        vm = PreparationViewModel(repository, handle)
        runCurrent()
        assertEquals(planDraft, vm.state.value.page.draft)
        entries.accept = true
        vm.act(PreparationAction.Save)
        vm.act(PreparationAction.Save)
        runCurrent()
        assertEquals(planDraft.id, entries.feed.value.entries.single().id)
        assertNull(vm.state.value.page.draft)
        vm.act(PreparationAction.Edit(PreparationDraft.Topic(title = "Для нашей пары")))
        entries.feed.value = PairFeed(alice.copy(pairId = "another"), emptyList())
        runCurrent()
        assertNull(vm.state.value.page.draft)
        assertNull(vm.state.value.page.planId)
    }

    @Test
    fun remoteChangesDoNotGetOverwrittenByAnOlderEditor() = runTest(dispatcher) {
        runCurrent()
        save(planDraft)
        runCurrent()
        vm.act(PreparationAction.Edit(requireNotNull(vm.state.value.plan).draft().copy(title = "Старая правка")))
        repository.savePlan(alice, planDraft.id, exam.copy(title = "Новая версия"))
        runCurrent()
        vm.act(PreparationAction.Save)
        runCurrent()
        assertEquals(PreparationError.CHANGED, vm.state.value.error)
        assertIs<PreparationDraft.Plan>(vm.state.value.page.draft)
        assertEquals("Новая версия", vm.state.value.plan?.details?.title)
        entries.remove(planDraft.id, alice)
        runCurrent()
        assertNull(vm.state.value.page.draft)
        assertNull(vm.state.value.page.planId)
        assertEquals(PreparationError.REMOVED, vm.state.value.error)
    }
}
