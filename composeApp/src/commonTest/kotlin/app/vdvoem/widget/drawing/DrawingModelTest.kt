package app.vdvoem.widget.drawing

import app.vdvoem.core.domain.repository.*
import kotlin.test.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class DrawingModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val access = PreferenceAccess("mine", "pair", true)
    private val image = Drawing(1, listOf(Line(1, 2, listOf(Dot(100, 200)))))
    private val writes = mutableListOf<PairEntry>()
    private val feed = MutableStateFlow(PairFeed(access, emptyList()))
    private val repository = object : PairEntryRepository {
        override fun observe(vararg kinds: String) = feed.take(1)
        override suspend fun save(kind: String, id: String, payload: String, shared: Boolean,
                                  access: PreferenceAccess, parentId: String): Boolean {
            writes += PairEntry(id, kind, payload, access.ownerDeviceId, access.pairId, shared, 10, 1, parentId)
            return true
        }
        override suspend fun remove(id: String, access: PreferenceAccess) = error("Unexpected deletion")
    }

    @BeforeTest fun setup() = Dispatchers.setMain(dispatcher)
    @AfterTest fun teardown() = Dispatchers.resetMain()

    @Test fun localDraftSurvivesReopeningAndCannotSendWithoutPair() = runTest(dispatcher) {
        val offline = PreferenceAccess("mine")
        feed.value = PairFeed(offline, emptyList())
        val model = DrawingModel(repository)
        runCurrent()
        model.edit(image)
        model.undo()
        assertFalse(model.state.drawing.hasInk)
        model.redo()
        model.send()
        runCurrent()
        val saved = writes.single()
        assertFalse(saved.shared)
        assertEquals("drawingDraft", saved.kind)
        feed.value = PairFeed(offline, writes.toList())
        val restored = DrawingModel(repository)
        runCurrent()
        assertEquals(image, restored.state.drawing)
    }

    @Test fun sendReusesOwnRootAndHideOnlyWritesLocally() = runTest(dispatcher) {
        val mine = PairEntry("own", "drawing", image.encode(), "mine", "pair", true, 10, 1)
        val theirs = mine.copy(id = "other", ownerDeviceId = "partner")
        feed.value = PairFeed(access, listOf(theirs, mine))
        val model = DrawingModel(repository)
        runCurrent()
        model.edit(image)
        model.send()
        runCurrent()
        model.send()
        runCurrent()
        assertEquals(listOf("own", "own"), writes.filter { it.shared }.map { it.id })
        model.hide()
        runCurrent()
        val hidden = writes.last()
        assertFalse(hidden.shared)
        assertEquals("drawingHidden", hidden.kind)
        assertNull(receivedDrawing(PairFeed(access, listOf(theirs, hidden))))
    }
}
