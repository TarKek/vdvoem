package app.vdvoem.ui.presents

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.model.ExtraPreference
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.repository.PartnerPreferencesRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.repository.PreferenceCards
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PreferencesViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `extras survive same frame edits recreation and individual clearing before first share`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val handle = SavedStateHandle()
        val original = PreferencesViewModel(repository, handle)
        runCurrent()
        original.editOwn()
        original.updateFields { copy(treats = "Фрукты") }
        original.updateFields { withExtra(ExtraPreference.RingSize, "17") }
        original.updateFields { withExtra(ExtraPreference.Drinks, "  Чай\nКофе  ") }
        original.updateFields { withExtra(ExtraPreference.RingSize, "") }
        original.closeEditor()
        original.viewModelScope.cancel()

        val restoredHandle = handle.recreated()
        val restored = PreferencesViewModel(repository, restoredHandle)
        runCurrent()
        restored.editOwn()
        val expected = PreferenceFields(treats = "Фрукты", extra = mapOf("drinks" to "  Чай\nКофе  "))
        assertEquals(expected, restored.state.value.draft?.fields)
        restored.save()
        assertTrue(restored.state.value.confirmSharing)
        assertTrue(repository.saveCalls.isEmpty())
        restored.confirmSave()
        runCurrent()
        assertEquals(expected to "owner-a", repository.saveCalls.single())
        assertTrue(restoredHandle.keys().isEmpty())
        restored.viewModelScope.cancel()
    }

    @Test
    fun `clearing own snapshot requires save and leaves partner untouched even after a failed write`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val own = preference("owner-a", PreferenceFields(note = "Чай", extra = mapOf("brands" to "A"))).copy(pairId = "pair")
        val partner = preference("partner", PreferenceFields(extra = mapOf("brands" to "B"))).copy(pairId = "pair")
        repository.cards.value = PreferenceCards(own, partner, PreferenceAccess("owner-a", "pair", true))
        val vm = PreferencesViewModel(repository)
        runCurrent()
        vm.editOwn()
        assertEquals(own.fields, vm.state.value.draft?.fields)
        vm.updateFields { PreferenceFields() }
        assertEquals(own, vm.state.value.own)
        repository.failSave = true
        vm.save()
        runCurrent()
        assertTrue(vm.state.value.saveFailed)
        assertEquals(PreferenceFields(), vm.state.value.draft?.fields)
        repository.failSave = false
        vm.save()
        runCurrent()
        assertEquals(PreferenceFields() to "owner-a", repository.saveCalls.last())
        assertEquals(partner, vm.state.value.partner)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `foreign own snapshot and stale partner are hidden and new owner cannot restore old extras`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val foreign = preference("old", PreferenceFields(extra = mapOf("brands" to "old"))).copy(pairId = "old-pair")
        repository.cards.value = PreferenceCards(foreign, foreign, PreferenceAccess("owner-a", "pair", true))
        val handle = SavedStateHandle()
        val vm = PreferencesViewModel(repository, handle)
        runCurrent()
        assertNull(vm.state.value.own)
        assertNull(vm.state.value.partner)
        vm.editOwn()
        assertEquals(PreferenceFields(), vm.state.value.draft?.fields)
        vm.updateFields { withExtra(ExtraPreference.Interests, "Кино") }
        vm.save()
        repository.cards.value = PreferenceCards(access = PreferenceAccess("owner-b", "pair", true))
        runCurrent()
        vm.confirmSave()
        runCurrent()
        assertTrue(handle.keys().isEmpty())
        assertNull(vm.state.value.draft)
        assertTrue(repository.saveCalls.isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun `first save needs explicit confirmation and binds owner before pair connection`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val viewModel = PreferencesViewModel(repository)
        runCurrent()
        assertTrue(viewModel.state.value.canEdit)
        viewModel.editOwn()
        val fields = PreferenceFields(clothingSize = "M (EU)", shoeSize = "39", avoid = "Лилии")
        viewModel.updateFields { fields }
        viewModel.save()
        runCurrent()

        assertTrue(viewModel.state.value.confirmSharing)
        assertTrue(repository.saveCalls.isEmpty())
        viewModel.confirmSave()
        runCurrent()

        assertEquals(listOf(fields to "owner-a"), repository.saveCalls)
        assertEquals(fields, viewModel.state.value.own?.fields)
        assertTrue(viewModel.state.value.saved)
        assertNull(viewModel.state.value.draft)
        assertFalse(viewModel.state.value.isEditing)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `legacy draft keeps free text and shoes survive a clothing-only clear and recreation`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val legacy = "  M / 46, обувь EU 38\nДля бега 39  "
        val savedState = SavedStateHandle(mapOf(
            "preferences.draft.owner" to "owner-a",
            "preferences.draft.editing" to true,
            "preferences.draft.sizes" to legacy
        ))
        val editor = PreferencesViewModel(repository, savedState)
        runCurrent()
        val fields = assertNotNull(editor.state.value.draft).fields
        assertEquals(PreferenceFields(clothingSize = legacy), fields)
        editor.updateFields { copy(shoeSize = "39 / 25 см") }
        editor.viewModelScope.cancel()

        val restored = PreferencesViewModel(repository, savedState.recreated())
        runCurrent()
        val both = assertNotNull(restored.state.value.draft).fields
        assertEquals(fields.copy(shoeSize = "39 / 25 см"), both)
        restored.updateFields { copy(clothingSize = "") }
        restored.save()
        restored.confirmSave()
        runCurrent()
        assertEquals(PreferenceFields(shoeSize = "39 / 25 см"), repository.saveCalls.single().first)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `previous draft keeps all likes and avoid when dislikes are edited independently`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val legacy = PreferenceFields(
            treats = "  Мёд\nМармелад  ", flowers = "Пионы", fragrances = "Ваниль", avoid = "Животные",
            clothingSize = "M / 46", shoeSize = "39", note = "Без упаковки"
        )
        val state = SavedStateHandle(mapOf(
            "preferences.draft.owner" to "owner-a", "preferences.draft.editing" to true,
            "preferences.draft.sizes" to legacy.clothingSize, "preferences.draft.shoeSize" to legacy.shoeSize,
            "preferences.draft.treats" to legacy.treats, "preferences.draft.flowers" to legacy.flowers,
            "preferences.draft.fragrances" to legacy.fragrances, "preferences.draft.avoid" to legacy.avoid,
            "preferences.draft.note" to legacy.note
        ))
        val editor = PreferencesViewModel(repository, state)
        runCurrent()
        assertEquals(legacy, editor.state.value.draft?.fields)
        val filled = legacy.copy(dislikedTreats = "Халва\nЗефир", dislikedFlowers = "Лилии", dislikedFragrances = "Табак")
        editor.updateFields { copy(dislikedTreats = filled.dislikedTreats) }
        editor.updateFields { copy(dislikedFlowers = filled.dislikedFlowers) }
        editor.updateFields { copy(dislikedFragrances = filled.dislikedFragrances) }
        assertEquals(filled, editor.state.value.draft?.fields)
        editor.save()
        editor.confirmSave()
        runCurrent()
        assertEquals(filled, editor.state.value.own?.fields)
        assertTrue(state.keys().isEmpty())

        for (changes in listOf(
            filled.copy(dislikedTreats = ""), filled.copy(flowers = ""),
            filled.copy(dislikedFragrances = ""), filled
        )) {
            editor.editOwn()
            editor.updateFields { changes }
            editor.save()
            runCurrent()
            assertEquals(changes, repository.saveCalls.last().first)
            assertEquals(changes, editor.state.value.own?.fields)
        }
        editor.viewModelScope.cancel()
    }

    @Test
    fun `oversized fields remain in restored draft and cannot save until corrected`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val savedState = SavedStateHandle()
        val viewModel = PreferencesViewModel(repository, savedState)
        runCurrent()
        viewModel.editOwn()
        val oversized = "Я".repeat(4_001)
        val invalidDrafts = listOf(
            PreferenceFields(clothingSize = oversized),
            PreferenceFields(shoeSize = oversized),
            PreferenceFields(treats = oversized),
            PreferenceFields(dislikedTreats = oversized),
            PreferenceFields(flowers = oversized),
            PreferenceFields(dislikedFlowers = oversized),
            PreferenceFields(fragrances = oversized),
            PreferenceFields(dislikedFragrances = oversized),
            PreferenceFields(avoid = oversized),
            PreferenceFields(note = oversized)
        )
        invalidDrafts.forEach { fields ->
            viewModel.updateFields { fields }
            assertEquals(fields, viewModel.state.value.draft?.fields)
            assertFalse(viewModel.state.value.canSave)
            viewModel.save()
            viewModel.confirmSave()
            runCurrent()
            assertFalse(viewModel.state.value.confirmSharing)
            assertTrue(repository.saveCalls.isEmpty())
        }
        viewModel.viewModelScope.cancel()

        val restored = PreferencesViewModel(repository, savedState.recreated())
        runCurrent()
        assertEquals(invalidDrafts.last(), restored.state.value.draft?.fields)
        assertFalse(restored.state.value.canSave)
        restored.save()
        runCurrent()
        assertFalse(restored.state.value.confirmSharing)

        val allowed = "Я".repeat(4_000)
        val corrected = PreferenceFields(
            allowed, allowed, allowed, allowed, allowed, allowed, allowed,
            dislikedTreats = allowed, dislikedFlowers = allowed, dislikedFragrances = allowed
        )
        restored.updateFields { corrected }
        assertTrue(restored.state.value.canSave)
        restored.save()
        assertTrue(restored.state.value.confirmSharing)
        assertTrue(repository.saveCalls.isEmpty())
        restored.confirmSave()
        runCurrent()

        assertEquals(corrected to "owner-a", repository.saveCalls.single())
        assertEquals(corrected, restored.state.value.own?.fields)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `changing a confirmed draft to oversized requires correction and a new confirmation`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val viewModel = PreferencesViewModel(repository)
        runCurrent()
        viewModel.editOwn()
        viewModel.updateFields { copy(note = "Подарок") }
        viewModel.save()
        assertTrue(viewModel.state.value.confirmSharing)

        viewModel.updateFields { copy(note = "Я".repeat(4_001)) }
        viewModel.confirmSave()
        runCurrent()
        assertFalse(viewModel.state.value.confirmSharing)
        assertTrue(repository.saveCalls.isEmpty())

        val corrected = PreferenceFields(note = "Подарок без упаковки")
        viewModel.updateFields { corrected }
        viewModel.confirmSave()
        runCurrent()
        assertTrue(repository.saveCalls.isEmpty())
        viewModel.save()
        assertTrue(viewModel.state.value.confirmSharing)
        viewModel.confirmSave()
        runCurrent()

        assertEquals(corrected, repository.saveCalls.single().first)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `oversized edits to an existing card cannot bypass validation`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val original = preference("owner-a", PreferenceFields(flowers = "Розы"))
        repository.cards.value = repository.cards.value.copy(own = original)
        val viewModel = PreferencesViewModel(repository)
        runCurrent()
        viewModel.editOwn()
        viewModel.updateFields { copy(flowers = "Я".repeat(4_001)) }
        viewModel.save()
        runCurrent()

        assertEquals(original, viewModel.state.value.own)
        assertTrue(repository.saveCalls.isEmpty())
        assertFalse(viewModel.state.value.canSave)

        val corrected = PreferenceFields(flowers = "Пионы")
        viewModel.updateFields { corrected }
        viewModel.save()
        runCurrent()

        assertFalse(viewModel.state.value.confirmSharing)
        assertEquals(corrected, repository.saveCalls.single().first)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `failed save retains every field through return and recreation then retry succeeds`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository().apply { failSave = true }
        val savedState = SavedStateHandle()
        val original = PreferencesViewModel(repository, savedState)
        runCurrent()
        original.editOwn()
        val fields = PreferenceFields(
            "M / 46", "Шоколад", "Розы", "Цитрус", "Лилии", "Без упаковки", shoeSize = "39",
            dislikedTreats = "  Халва\nЗефир  ", dislikedFlowers = "Гвоздики", dislikedFragrances = "Мускус"
        )
        original.updateFields { fields }
        original.save()
        original.confirmSave()
        runCurrent()

        assertTrue(original.state.value.saveFailed)
        assertEquals(fields, original.state.value.draft?.fields)
        original.closeEditor()
        assertFalse(original.state.value.isEditing)
        assertEquals(fields, original.state.value.draft?.fields)
        original.viewModelScope.cancel()

        val restoredState = savedState.recreated()
        val restored = PreferencesViewModel(repository, restoredState)
        assertNull(restored.state.value.draft)
        runCurrent()
        assertEquals(fields, restored.state.value.draft?.fields)
        assertFalse(restored.state.value.isEditing)
        repository.failSave = false
        restored.editOwn()
        restored.save()
        restored.confirmSave()
        runCurrent()

        assertEquals(fields, restored.state.value.own?.fields)
        assertNull(restored.state.value.draft)
        assertFalse(restored.state.value.saveFailed)
        assertTrue(restoredState.keys().isEmpty())
        restored.viewModelScope.cancel()
    }

    @Test
    fun `restored editor stays hidden until its owner is verified`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val savedState = SavedStateHandle()
        val original = PreferencesViewModel(repository, savedState)
        runCurrent()
        original.editOwn()
        original.updateFields { copy(note = "Черновик") }
        original.viewModelScope.cancel()
        repository.loadGate = CompletableDeferred()
        val restored = PreferencesViewModel(repository, savedState.recreated())
        runCurrent()

        assertNull(restored.state.value.draft)
        assertFalse(restored.state.value.isEditing)
        assertFalse(restored.state.value.canEdit)
        repository.loadGate?.complete(Unit)
        runCurrent()

        assertEquals("Черновик", restored.state.value.draft?.fields?.note)
        assertTrue(restored.state.value.isEditing)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `restoration under another owner clears the previous draft`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val savedState = SavedStateHandle()
        val original = PreferencesViewModel(repository, savedState)
        runCurrent()
        original.editOwn()
        original.updateFields { copy(note = "Прежний владелец") }
        original.viewModelScope.cancel()
        repository.cards.value = PreferenceCards(access = PreferenceAccess(ownerDeviceId = "owner-b"))
        val restoredState = savedState.recreated()
        val restored = PreferencesViewModel(repository, restoredState)
        runCurrent()

        assertNull(restored.state.value.draft)
        assertFalse(restored.state.value.isEditing)
        assertTrue(restored.state.value.sessionChanged)
        assertTrue(restoredState.keys().isEmpty())
        restored.editOwn()
        assertEquals("owner-b", restored.state.value.draft?.ownerDeviceId)
        assertEquals(PreferenceFields(), restored.state.value.draft?.fields)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `changing pair with the same owner clears draft and sharing confirmation`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val savedState = SavedStateHandle()
        val viewModel = PreferencesViewModel(repository, savedState)
        runCurrent()
        viewModel.editOwn()
        viewModel.updateFields { copy(note = "Для прежней пары") }
        viewModel.save()
        repository.cards.value = PreferenceCards(
            access = PreferenceAccess(ownerDeviceId = "owner-a", pairId = "new-pair", connected = true)
        )
        runCurrent()

        assertNull(viewModel.state.value.draft)
        assertFalse(viewModel.state.value.confirmSharing)
        assertTrue(savedState.keys().isEmpty())
        viewModel.confirmSave()
        runCurrent()
        assertTrue(repository.saveCalls.isEmpty())
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `load error retains an open draft and retry reloads cards without replacing it`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val savedState = SavedStateHandle()
        val original = PreferencesViewModel(repository, savedState)
        runCurrent()
        original.editOwn()
        original.updateFields { copy(flowers = "Пионы") }
        original.viewModelScope.cancel()
        repository.failLoads = 1
        val restored = PreferencesViewModel(repository, savedState.recreated())
        runCurrent()

        assertTrue(restored.state.value.loadFailed)
        assertFalse(restored.state.value.canEdit)
        assertNull(restored.state.value.draft)
        restored.retryLoad()
        runCurrent()

        assertFalse(restored.state.value.loadFailed)
        assertFalse(restored.state.value.isLoading)
        assertEquals("Пионы", restored.state.value.draft?.fields?.flowers)
        assertTrue(restored.state.value.isEditing)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `stream failure hides loaded cards and draft until access is verified again`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val own = preference("owner-a", PreferenceFields(note = "Мои данные")).copy(pairId = "pair-a")
        val partner = preference("partner-a", PreferenceFields(note = "Данные партнёра")).copy(pairId = "pair-a")
        repository.cards.value = PreferenceCards(own, partner, PreferenceAccess("owner-a", "pair-a", true))
        val savedState = SavedStateHandle()
        val viewModel = PreferencesViewModel(repository, savedState)
        runCurrent()
        viewModel.editOwn()
        val draft = PreferenceFields(note = "Мой черновик")
        viewModel.updateFields { draft }
        repository.streamFailed.value = true
        runCurrent()

        assertTrue(viewModel.state.value.loadFailed)
        assertNull(viewModel.state.value.own)
        assertNull(viewModel.state.value.partner)
        assertNull(viewModel.state.value.access)
        assertNull(viewModel.state.value.draft)
        assertFalse(viewModel.state.value.isEditing)
        assertFalse(viewModel.state.value.canEdit)
        assertFalse(viewModel.state.value.canSave)
        assertTrue(savedState.keys().isNotEmpty())
        viewModel.save()
        viewModel.confirmSave()
        runCurrent()
        assertTrue(repository.saveCalls.isEmpty())

        repository.streamFailed.value = false
        repository.loadGate = CompletableDeferred()
        viewModel.retryLoad()
        runCurrent()
        assertTrue(viewModel.state.value.isLoading)
        assertNull(viewModel.state.value.partner)
        assertNull(viewModel.state.value.access)
        assertNull(viewModel.state.value.draft)
        repository.loadGate?.complete(Unit)
        runCurrent()

        assertEquals(own, viewModel.state.value.own)
        assertEquals(partner, viewModel.state.value.partner)
        assertEquals(draft, viewModel.state.value.draft?.fields)
        assertTrue(viewModel.state.value.isEditing)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `retry after stream failure rejects private draft belonging to the previous pair`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        repository.cards.value = PreferenceCards(
            partner = preference("partner-a", PreferenceFields(note = "Прежний партнёр")),
            access = PreferenceAccess("owner-a", "pair-a", true)
        )
        val savedState = SavedStateHandle()
        val viewModel = PreferencesViewModel(repository, savedState)
        runCurrent()
        viewModel.editOwn()
        viewModel.updateFields { copy(note = "Прежний черновик") }
        viewModel.save()
        assertTrue(viewModel.state.value.confirmSharing)
        repository.streamFailed.value = true
        runCurrent()
        assertFalse(viewModel.state.value.confirmSharing)
        assertNull(viewModel.state.value.partner)

        val newOwn = preference("owner-b", PreferenceFields(note = "Новая карточка"))
        repository.cards.value = PreferenceCards(own = newOwn, access = PreferenceAccess("owner-b", "pair-b", true))
        repository.streamFailed.value = false
        viewModel.retryLoad()
        runCurrent()

        assertEquals(newOwn, viewModel.state.value.own)
        assertNull(viewModel.state.value.partner)
        assertEquals("owner-b", viewModel.state.value.access?.ownerDeviceId)
        assertNull(viewModel.state.value.draft)
        assertFalse(viewModel.state.value.isEditing)
        assertTrue(viewModel.state.value.sessionChanged)
        assertTrue(savedState.keys().isEmpty())
        assertTrue(repository.saveCalls.isEmpty())
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `late save result cannot reveal a card after stream failure`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository().apply {
            saveGate = CompletableDeferred()
            ignoreSaveCancellation = true
        }
        val viewModel = PreferencesViewModel(repository)
        runCurrent()
        viewModel.editOwn()
        val draft = PreferenceFields(note = "Сохранение в процессе")
        viewModel.updateFields { draft }
        viewModel.save()
        viewModel.confirmSave()
        runCurrent()
        assertTrue(viewModel.state.value.isSaving)

        repository.streamFailed.value = true
        runCurrent()
        repository.saveGate?.complete(Unit)
        runCurrent()

        assertTrue(viewModel.state.value.loadFailed)
        assertNull(viewModel.state.value.access)
        assertNull(viewModel.state.value.own)
        assertNull(viewModel.state.value.draft)
        assertFalse(viewModel.state.value.saved)
        assertFalse(viewModel.state.value.isSaving)

        repository.streamFailed.value = false
        viewModel.retryLoad()
        runCurrent()
        assertEquals(draft, viewModel.state.value.draft?.fields)
        assertTrue(viewModel.state.value.isEditing)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `updates to saved card do not overwrite an edited draft`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository()
        val own = preference("owner-a", PreferenceFields(note = "Сохранено"))
        repository.cards.value = repository.cards.value.copy(own = own)
        val viewModel = PreferencesViewModel(repository)
        runCurrent()
        viewModel.editOwn()
        viewModel.updateFields { copy(note = "Мой черновик") }
        repository.cards.value = repository.cards.value.copy(own = own.copy(fields = PreferenceFields(note = "Обновлено")))
        runCurrent()

        assertEquals("Мой черновик", viewModel.state.value.draft?.fields?.note)
        viewModel.save()
        runCurrent()

        assertFalse(viewModel.state.value.confirmSharing)
        assertEquals("Мой черновик", repository.saveCalls.single().first.note)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `old save result is ignored after owner changes even if write ignores cancellation`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository().apply {
            saveGate = CompletableDeferred()
            ignoreSaveCancellation = true
        }
        val viewModel = PreferencesViewModel(repository)
        runCurrent()
        viewModel.editOwn()
        viewModel.updateFields { copy(note = "Старое") }
        viewModel.save()
        viewModel.confirmSave()
        runCurrent()
        assertTrue(viewModel.state.value.isSaving)

        val newOwn = preference("owner-b", PreferenceFields(note = "Новое"))
        repository.cards.value = PreferenceCards(own = newOwn, access = PreferenceAccess("owner-b"))
        runCurrent()
        repository.saveGate?.complete(Unit)
        runCurrent()

        assertEquals(newOwn, viewModel.state.value.own)
        assertNull(viewModel.state.value.draft)
        assertFalse(viewModel.state.value.isSaving)
        assertFalse(viewModel.state.value.saved)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `cancellation is not reported as save failure and keeps draft`() = runTest(dispatcher) {
        val repository = FakePreferencesRepository().apply { cancelSave = true }
        val viewModel = PreferencesViewModel(repository)
        runCurrent()
        viewModel.editOwn()
        viewModel.updateFields { copy(treats = "Манго") }
        viewModel.save()
        viewModel.confirmSave()
        runCurrent()

        assertNotNull(viewModel.state.value.draft)
        assertEquals("Манго", viewModel.state.value.draft?.fields?.treats)
        assertFalse(viewModel.state.value.saveFailed)
        assertFalse(viewModel.state.value.isSaving)
        viewModel.viewModelScope.cancel()
    }
}

private class FakePreferencesRepository : PartnerPreferencesRepository {
    val cards = MutableStateFlow(PreferenceCards(access = PreferenceAccess(ownerDeviceId = "owner-a")))
    val streamFailed = MutableStateFlow(false)
    val saveCalls = mutableListOf<Pair<PreferenceFields, String>>()
    var failLoads = 0
    var failSave = false
    var cancelSave = false
    var ignoreSaveCancellation = false
    var loadGate: CompletableDeferred<Unit>? = null
    var saveGate: CompletableDeferred<Unit>? = null

    override fun observe(): Flow<PreferenceCards> = flow {
        loadGate?.await()
        if (failLoads > 0) {
            failLoads--
            error("load failed")
        }
        emitAll(combine(cards, streamFailed) { snapshot, failed ->
            check(!failed) { "stream failed" }
            snapshot
        })
    }

    override suspend fun saveOwn(fields: PreferenceFields, expectedOwnerDeviceId: String): PartnerPreferences {
        saveCalls += fields to expectedOwnerDeviceId
        if (cancelSave) throw CancellationException("cancel save")
        if (failSave) error("save failed")
        if (ignoreSaveCancellation) {
            withContext(NonCancellable) { saveGate?.await() }
        } else {
            saveGate?.await()
        }
        return preference(expectedOwnerDeviceId, fields)
    }

    override fun observeAllIncludingDeleted(): Flow<List<PartnerPreferences>> = emptyFlow()

    override suspend fun mergeRemote(items: List<PartnerPreferences>, access: PreferenceAccess) = Unit

    override suspend fun detachPartner() = Unit

    override suspend fun attachOwn(pairId: String) = Unit
}

private fun preference(owner: String, fields: PreferenceFields): PartnerPreferences = PartnerPreferences(
    id = "card-$owner",
    pairId = "",
    ownerDeviceId = owner,
    fields = fields,
    updatedAt = 10L
)

private fun SavedStateHandle.recreated(): SavedStateHandle = SavedStateHandle(
    keys().associateWith { get<Any?>(it) }
)
