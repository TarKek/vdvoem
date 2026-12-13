package app.vdvoem.feature.support

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

internal enum class Confirmation { CLEAR, REMOVE }
internal enum class SupportError { LOAD, SAVE, TOO_LONG }

internal data class SupportState(
    val cards: SupportCards? = null,
    val partnerPage: Boolean = false,
    val choosing: Boolean = false,
    val draft: SupportDraft? = null,
    val confirmation: Confirmation? = null,
    val saving: Boolean = false,
    val error: SupportError? = null
) {
    fun receive(next: SupportCards): SupportState {
        // Смена пары, автора или оригинала закрывает редактор и устаревшее подтверждение.
        if (cards == null || next.access != cards.access) return SupportState(cards = next)
        if (next.own != cards.own) return SupportState(cards = next, partnerPage = partnerPage)
        return copy(cards = next)
    }
}

internal sealed interface SupportAction {
    data object Retry : SupportAction
    data class Page(val partner: Boolean) : SupportAction
    data object Choose : SupportAction
    data class Edit(val draft: SupportDraft) : SupportAction
    data class Ask(val confirmation: Confirmation) : SupportAction
    data object Cancel : SupportAction
    data object Save : SupportAction
    data object SaveExisting : SupportAction
    data object Confirm : SupportAction
}

class SupportViewModel(private val repository: SupportRepository) : ViewModel() {
    private val current = MutableStateFlow(SupportState())
    internal val state = current.asStateFlow()

    init { observe() }

    private fun observe() {
        current.value = SupportState()
        viewModelScope.launch {
            repository.observe().catch { current.value = SupportState(error = SupportError.LOAD) }
                .collect { current.value = current.value.receive(it) }
        }
    }

    internal fun handle(action: SupportAction) {
        val state = current.value
        if (state.saving) return
        if (action == SupportAction.Retry && state.error == SupportError.LOAD) return observe()
        val cards = state.cards ?: return
        if (action is SupportAction.Page) {
            current.value = SupportState(cards, partnerPage = action.partner)
            return
        }
        if (state.partnerPage) return
        val ready = state.copy(error = null)
        when (action) {
            SupportAction.Choose -> current.value = ready.copy(choosing = true)
            is SupportAction.Edit -> current.value = ready.copy(choosing = false, draft = action.draft)
            is SupportAction.Ask -> current.value = ready.copy(confirmation = action.confirmation)
            SupportAction.Cancel -> current.value = if (state.confirmation != null) ready.copy(confirmation = null)
                else SupportState(cards)
            SupportAction.Save -> {
                val draft = state.draft?.takeIf { it.canSave } ?: return
                val guide = cards.guide.edit(draft)
                if (guide == cards.guide && !cards.isLegacyPrivate) current.value = SupportState(cards)
                else write(cards) { repository.save(cards, guide) }
            }
            SupportAction.SaveExisting -> {
                if (cards.isLegacyPrivate && state.draft == null) write(cards) { repository.save(cards, cards.guide) }
            }
            SupportAction.Confirm -> when (state.confirmation) {
                Confirmation.CLEAR -> write(cards) { repository.save(cards, SupportGuide()) }
                Confirmation.REMOVE -> {
                    val draft = state.draft ?: return
                    write(cards) { repository.removeAnswer(cards, draft) }
                }
                null -> Unit
            }
            else -> Unit
        }
    }

    private fun write(cards: SupportCards, operation: suspend () -> Boolean) {
        current.value = current.value.copy(saving = true, error = null)
        viewModelScope.launch {
            val error = try {
                if (operation()) return@launch
                SupportError.SAVE
            } catch (e: CancellationException) {
                throw e
            } catch (_: GuideTooLong) {
                SupportError.TOO_LONG
            } catch (_: Exception) {
                SupportError.SAVE
            }
            // Успешная запись закрывает форму при получении новой версии из Room.
            val latest = current.value
            if (latest.saving && latest.cards != null &&
                latest.cards.access == cards.access && latest.cards.own == cards.own
            ) {
                current.value = latest.copy(saving = false, error = error)
            }
        }
    }
}
