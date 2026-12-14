package app.vdvoem.feature.quizzes.guess

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class GuessUiState(
    val game: GuessGame? = null,
    val selectedId: String? = null,
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
    val loadFailed: Boolean = false
)

class GuessViewModel(entries: PairEntryRepository) : ViewModel() {
    private val repository = GuessRepository(entries)
    private val mutableState = MutableStateFlow(GuessUiState())
    internal val state = mutableState.asStateFlow()
    private var observation: Job? = null

    init {
        load()
    }

    internal fun load() {
        observation?.cancel()
        mutableState.value = GuessUiState()
        observation = viewModelScope.launch {
            repository.observe().catch {
                mutableState.value = GuessUiState(loadFailed = true)
            }.collect { game ->
                mutableState.update { current ->
                    if (current.game?.access != game.access) GuessUiState(game = game)
                    else current.copy(game = game)
                }
            }
        }
    }

    internal fun select(id: String?) {
        mutableState.update { it.copy(selectedId = id, saveFailed = false) }
    }

    internal fun start(category: GuessCategory?) = save { access -> repository.start(access, category) }

    internal fun answer(id: String, choice: GuessAnswer) = save { access ->
        id.takeIf { repository.submit(access, id, choice) }
    }

    private fun save(write: suspend (PreferenceAccess) -> String?) {
        val snapshot = state.value
        val access = snapshot.game?.access ?: return
        if (snapshot.saving) return
        mutableState.value = snapshot.copy(saving = true, saveFailed = false)
        viewModelScope.launch {
            val id = try {
                write(access)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            mutableState.update { current ->
                // Не возвращаем игрока на экран, который он уже закрыл во время записи.
                when {
                    current.game?.access != access -> current
                    current.selectedId != snapshot.selectedId -> current.copy(saving = false)
                    else -> current.copy(saving = false, saveFailed = id == null, selectedId = id ?: current.selectedId)
                }
            }
        }
    }
}
