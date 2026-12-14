package app.vdvoem.ui.presents

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.MAX_PREFERENCE_FIELD_LENGTH
import app.vdvoem.core.domain.model.PREFERENCE_EXTRA_KEYS
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.repository.PartnerPreferencesRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.repository.PreferenceCards
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal const val MAX_PREFERENCE_FIELD_CHARS = MAX_PREFERENCE_FIELD_LENGTH

data class PreferenceDraft(
    val ownerDeviceId: String,
    val pairId: String,
    val fields: PreferenceFields = PreferenceFields()
)

data class PreferencesUiState(
    val own: PartnerPreferences? = null,
    val partner: PartnerPreferences? = null,
    val access: PreferenceAccess? = null,
    val draft: PreferenceDraft? = null,
    val isEditing: Boolean = false,
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val isSaving: Boolean = false,
    val saveFailed: Boolean = false,
    val saved: Boolean = false,
    val confirmSharing: Boolean = false,
    val sessionChanged: Boolean = false
) {
    val canEdit: Boolean
        get() = !isLoading && !loadFailed && !access?.ownerDeviceId.isNullOrBlank()

    val canSave: Boolean
        get() {
            val currentDraft = draft ?: return false
            val currentAccess = access ?: return false
            return canEdit && isEditing && !isSaving && currentDraft.belongsTo(currentAccess) &&
                currentDraft.fields.hasValidLengths()
        }
}

private fun PreferenceDraft.belongsTo(access: PreferenceAccess): Boolean =
    ownerDeviceId.isNotBlank() && ownerDeviceId == access.ownerDeviceId && pairId == access.pairId

/** Черновик показывается только после проверки его владельца по текущему доступу. */
class PreferencesViewModel(
    private val repository: PartnerPreferencesRepository,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {
    private var retainedDraft = restoreDraft()
    private var editorOpen = retainedDraft != null && savedStateHandle.get<Boolean>(KEY_EDITING) == true
    private var observation: Job? = null
    private var saving: Job? = null
    private var sessionGeneration = 0L

    private val _state = MutableStateFlow(PreferencesUiState())
    val state: StateFlow<PreferencesUiState> = _state.asStateFlow()

    init {
        retryLoad()
    }

    fun retryLoad() {
        if (observation?.isActive == true) return
        _state.value = _state.value.copy(isLoading = true, loadFailed = false)
        observation = viewModelScope.launch {
            try {
                var received = false
                repository.observe().collect { cards ->
                    received = true
                    acceptCards(cards)
                }
                if (!received) {
                    markLoadFailed()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                markLoadFailed()
            }
        }
    }

    fun editOwn() {
        val current = _state.value
        val access = current.access ?: return
        if (!current.canEdit || current.isSaving) return
        val draft = retainedDraft?.takeIf { it.belongsTo(access) } ?: PreferenceDraft(
            ownerDeviceId = access.ownerDeviceId,
            pairId = access.pairId,
            fields = current.own?.fields ?: PreferenceFields()
        )
        retainedDraft = draft
        editorOpen = true
        persistDraft()
        _state.value = current.copy(
            draft = draft,
            isEditing = true,
            saveFailed = false,
            saved = false,
            sessionChanged = false
        )
    }

    /** Несколько полей могут измениться до следующей отрисовки формы. */
    fun updateFields(change: PreferenceFields.() -> PreferenceFields) {
        val current = _state.value
        val draft = current.draft ?: return
        if (!current.isEditing || current.isSaving || current.access?.let { draft.belongsTo(it) } != true) return
        retainedDraft = draft.copy(fields = draft.fields.change())
        persistDraft()
        _state.value = current.copy(draft = retainedDraft, saveFailed = false, saved = false, confirmSharing = false)
    }

    /** Возврат к карточке сохраняет черновик, в том числе после ошибки записи. */
    fun closeEditor() {
        if (_state.value.isSaving) return
        editorOpen = false
        persistDraft()
        _state.value = _state.value.copy(isEditing = false, confirmSharing = false)
    }

    fun save() {
        val current = _state.value
        if (!current.canSave) return
        if (current.own == null) {
            _state.value = current.copy(confirmSharing = true)
        } else {
            performSave()
        }
    }

    fun cancelSharingConfirmation() {
        _state.value = _state.value.copy(confirmSharing = false)
    }

    fun confirmSave() {
        if (!_state.value.confirmSharing) return
        performSave()
    }

    private fun performSave() {
        val current = _state.value
        if (!current.canSave) return
        val draft = current.draft ?: return
        val generation = sessionGeneration
        _state.value = current.copy(isSaving = true, saveFailed = false, confirmSharing = false, saved = false)
        saving = viewModelScope.launch {
            try {
                val saved = repository.saveOwn(draft.fields, expectedOwnerDeviceId = draft.ownerDeviceId)
                if (generation != sessionGeneration) return@launch
                check(saved.ownerDeviceId == draft.ownerDeviceId)
                retainedDraft = null
                editorOpen = false
                persistDraft()
                _state.value = _state.value.copy(
                    own = saved.takeIf { it.deletedAt == null },
                    draft = null,
                    isEditing = false,
                    isSaving = false,
                    saveFailed = false,
                    saved = true
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (generation == sessionGeneration) {
                    _state.value = _state.value.copy(isSaving = false, saveFailed = true)
                }
            } finally {
                if (generation == sessionGeneration && _state.value.isSaving) {
                    _state.value = _state.value.copy(isSaving = false)
                }
            }
        }
    }

    /** После ошибки доступ неизвестен; карточки и черновик остаются скрыты до проверки сессии. */
    private fun markLoadFailed() {
        sessionGeneration++
        saving?.cancel()
        saving = null
        _state.value = _state.value.copy(
            own = null,
            partner = null,
            access = null,
            draft = null,
            isEditing = false,
            isLoading = false,
            loadFailed = true,
            isSaving = false,
            saveFailed = false,
            saved = false,
            confirmSharing = false
        )
    }

    private fun acceptCards(cards: PreferenceCards) {
        val current = _state.value
        val access = cards.access
        val changed = current.access?.let {
            it.ownerDeviceId != access.ownerDeviceId || it.pairId != access.pairId
        } == true
        val invalidDraft = retainedDraft?.belongsTo(access) == false
        if (changed || invalidDraft) {
            sessionGeneration++
            saving?.cancel()
            saving = null
            retainedDraft = null
            editorOpen = false
            persistDraft()
        }
        _state.value = current.copy(
            own = cards.own?.takeIf {
                it.deletedAt == null && access.ownerDeviceId.isNotBlank() && it.ownerDeviceId == access.ownerDeviceId
            },
            partner = cards.partner?.takeIf {
                access.connected && access.pairId.isNotBlank() && it.pairId == access.pairId &&
                    access.ownerDeviceId.isNotBlank() && it.ownerDeviceId.isNotBlank() &&
                    it.ownerDeviceId != access.ownerDeviceId && it.deletedAt == null
            },
            access = access,
            draft = retainedDraft,
            isEditing = editorOpen,
            isLoading = false,
            loadFailed = false,
            isSaving = !changed && !invalidDraft && current.isSaving,
            saveFailed = !changed && !invalidDraft && current.saveFailed,
            saved = !changed && current.saved,
            confirmSharing = !changed && !invalidDraft && current.confirmSharing,
            sessionChanged = invalidDraft || current.sessionChanged
        )
    }

    private fun restoreDraft(): PreferenceDraft? {
        val owner = savedStateHandle.get<String>(KEY_OWNER)?.takeIf { it.isNotBlank() } ?: return null
        return PreferenceDraft(
            ownerDeviceId = owner,
            pairId = savedStateHandle[KEY_PAIR] ?: "",
            fields = PreferenceFields(
                clothingSize = savedStateHandle[KEY_CLOTHING_SIZE] ?: "",
                shoeSize = savedStateHandle[KEY_SHOE_SIZE] ?: "",
                treats = savedStateHandle[KEY_TREATS] ?: "",
                dislikedTreats = savedStateHandle[KEY_DISLIKED_TREATS] ?: "",
                flowers = savedStateHandle[KEY_FLOWERS] ?: "",
                dislikedFlowers = savedStateHandle[KEY_DISLIKED_FLOWERS] ?: "",
                fragrances = savedStateHandle[KEY_FRAGRANCES] ?: "",
                dislikedFragrances = savedStateHandle[KEY_DISLIKED_FRAGRANCES] ?: "",
                avoid = savedStateHandle[KEY_AVOID] ?: "",
                note = savedStateHandle[KEY_NOTE] ?: "",
                extra = buildMap {
                    EXTRA_DRAFT_KEYS.forEach { (key, handleKey) ->
                        savedStateHandle.get<String>(handleKey)?.let { put(key, it) }
                    }
                }
            )
        )
    }

    private fun persistDraft() {
        val draft = retainedDraft
        if (draft == null) {
            DRAFT_KEYS.forEach { savedStateHandle.remove<Any>(it) }
            return
        }
        savedStateHandle[KEY_OWNER] = draft.ownerDeviceId
        savedStateHandle[KEY_PAIR] = draft.pairId
        savedStateHandle[KEY_EDITING] = editorOpen
        savedStateHandle[KEY_CLOTHING_SIZE] = draft.fields.clothingSize
        savedStateHandle[KEY_SHOE_SIZE] = draft.fields.shoeSize
        savedStateHandle[KEY_TREATS] = draft.fields.treats
        savedStateHandle[KEY_DISLIKED_TREATS] = draft.fields.dislikedTreats
        savedStateHandle[KEY_FLOWERS] = draft.fields.flowers
        savedStateHandle[KEY_DISLIKED_FLOWERS] = draft.fields.dislikedFlowers
        savedStateHandle[KEY_FRAGRANCES] = draft.fields.fragrances
        savedStateHandle[KEY_DISLIKED_FRAGRANCES] = draft.fields.dislikedFragrances
        savedStateHandle[KEY_AVOID] = draft.fields.avoid
        savedStateHandle[KEY_NOTE] = draft.fields.note
        EXTRA_DRAFT_KEYS.forEach { (key, handleKey) ->
            val value = draft.fields.extra[key]
            if (value == null) savedStateHandle.remove<String>(handleKey) else savedStateHandle[handleKey] = value
        }
    }

    private companion object {
        const val KEY_OWNER = "preferences.draft.owner"
        const val KEY_PAIR = "preferences.draft.pair"
        const val KEY_EDITING = "preferences.draft.editing"
        // До разделения здесь был свободный текст. Сохраняем его целиком, включая разделители.
        const val KEY_CLOTHING_SIZE = "preferences.draft.sizes"
        const val KEY_SHOE_SIZE = "preferences.draft.shoeSize"
        const val KEY_TREATS = "preferences.draft.treats"
        const val KEY_DISLIKED_TREATS = "preferences.draft.dislikedTreats"
        const val KEY_FLOWERS = "preferences.draft.flowers"
        const val KEY_DISLIKED_FLOWERS = "preferences.draft.dislikedFlowers"
        const val KEY_FRAGRANCES = "preferences.draft.fragrances"
        const val KEY_DISLIKED_FRAGRANCES = "preferences.draft.dislikedFragrances"
        const val KEY_AVOID = "preferences.draft.avoid"
        const val KEY_NOTE = "preferences.draft.note"
        val EXTRA_DRAFT_KEYS = PREFERENCE_EXTRA_KEYS.associateWith { "preferences.draft.extra.$it" }
        val DRAFT_KEYS = listOf(
            KEY_OWNER, KEY_PAIR, KEY_EDITING, KEY_CLOTHING_SIZE, KEY_SHOE_SIZE,
            KEY_TREATS, KEY_DISLIKED_TREATS, KEY_FLOWERS, KEY_DISLIKED_FLOWERS,
            KEY_FRAGRANCES, KEY_DISLIKED_FRAGRANCES, KEY_AVOID, KEY_NOTE
        ) + EXTRA_DRAFT_KEYS.values
    }
}
