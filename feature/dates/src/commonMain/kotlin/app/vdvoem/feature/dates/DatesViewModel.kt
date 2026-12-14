package app.vdvoem.feature.dates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.repository.PairEntryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

internal enum class DateSource { ALL, OURS, BUILT_IN }

internal data class DateFilters(
    val source: DateSource = DateSource.ALL,
    val favoritesOnly: Boolean = false,
    val budget: Budget? = null,
    val category: DateCategory? = null,
    val atHome: Boolean? = null
) {
    fun matches(idea: DateOption, favorite: Boolean): Boolean {
        val included = when (source) {
            DateSource.ALL -> true
            DateSource.OURS -> idea is SharedDate
            DateSource.BUILT_IN -> idea is DateIdea
        }
        return included && (!favoritesOnly || favorite) && (budget == null || idea.budget == budget) &&
            (category == null || idea.category == category) && (atHome == null || atHome == idea.atHome)
    }
}

internal data class DateEditor(val original: SharedDate?)

internal data class DatesUiState(
    val collection: DateCollection? = null,
    val filters: DateFilters = DateFilters(),
    val pickedId: String? = null,
    val shownCount: Int = 0,
    val editor: DateEditor? = null,
    val busy: Boolean = false,
    val loadFailed: Boolean = false,
    val writeFailed: Boolean = false
) {
    val favorites = collection?.favorites.orEmpty().keys
    val ideas = (collection?.dates.orEmpty() + DateIdeas.all).filter { filters.matches(it, it.id in favorites) }
    // Партнёр может изменить или удалить идею, пока она выбрана.
    val randomIdea = ideas.firstOrNull { it.id == pickedId }
    val canWrite get() = collection != null && !busy && !loadFailed

    fun pick(random: Random = Random.Default): DatesUiState {
        if (ideas.isEmpty()) return this
        val pool = if (ideas.size == 1) ideas else ideas.filterNot { it.id == pickedId }
        return copy(pickedId = pool.random(random).id, shownCount = shownCount + 1)
    }
}

internal sealed interface DatesAction {
    data class Filter(val filters: DateFilters) : DatesAction
    data object Pick : DatesAction
    data class Favorite(val idea: DateOption) : DatesAction
    data class Edit(val original: SharedDate? = null) : DatesAction
    data class Save(val details: DateDetails) : DatesAction
    data class Delete(val idea: SharedDate) : DatesAction
    data object Cancel : DatesAction
    data object ClearError : DatesAction
    data object Retry : DatesAction
}

class DatesViewModel(entries: PairEntryRepository) : ViewModel() {
    private val repository = DateIdeasRepository(entries)
    private val current = MutableStateFlow(DatesUiState())
    internal val state: StateFlow<DatesUiState> = current.asStateFlow()

    init { observe() }

    private fun observe() {
        current.update { it.copy(loadFailed = false) }
        viewModelScope.launch {
            repository.observe().catch {
                current.update { it.copy(loadFailed = true) }
            }.collect { collection ->
                current.update { state ->
                    if (state.collection != null && state.collection.access != collection.access) {
                        DatesUiState(collection = collection, filters = state.filters)
                    } else {
                        state.copy(collection = collection)
                    }
                }
            }
        }
    }

    internal fun onAction(action: DatesAction) {
        val state = current.value
        when (action) {
            is DatesAction.Filter -> current.update { it.copy(filters = action.filters, pickedId = null) }
            DatesAction.Pick -> current.update { it.pick() }
            is DatesAction.Favorite -> write { repository.toggleFavorite(it, action.idea) }
            is DatesAction.Edit -> if (state.canWrite) {
                current.update { it.copy(editor = DateEditor(action.original), writeFailed = false) }
            }
            is DatesAction.Save -> {
                val editor = state.editor ?: return
                write { repository.save(it, editor.original, action.details) }
            }
            is DatesAction.Delete -> write { repository.remove(it, action.idea) }
            DatesAction.Cancel -> if (!state.busy) current.update { it.copy(editor = null, writeFailed = false) }
            DatesAction.ClearError -> current.update { it.copy(writeFailed = false) }
            DatesAction.Retry -> if (state.loadFailed) observe()
        }
    }

    private fun write(operation: suspend (DateCollection) -> Boolean) {
        val state = current.value
        val collection = state.collection ?: return
        if (!state.canWrite) return
        current.update { it.copy(busy = true, writeFailed = false) }
        viewModelScope.launch {
            val saved = try {
                operation(collection)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            current.update {
                if (it.collection?.access != collection.access) return@update it
                val created = saved && state.editor != null && state.editor.original == null
                it.copy(
                    busy = false, writeFailed = !saved,
                    editor = if (saved) null else it.editor,
                    filters = if (created) DateFilters() else it.filters,
                    pickedId = if (created) null else it.pickedId
                )
            }
        }
    }
}
