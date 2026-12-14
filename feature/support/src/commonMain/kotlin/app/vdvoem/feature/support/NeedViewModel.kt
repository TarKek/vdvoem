package app.vdvoem.feature.support

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.repository.PairEntryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class NeedState(
    val needs: Needs? = null, val loadingFailed: Boolean = false,
    val saving: Boolean = false, val saveFailed: Boolean = false
)

class NeedViewModel(entries: PairEntryRepository) : ViewModel() {
    private val repository = NeedRepository(entries)
    private val mutable = MutableStateFlow(NeedState())
    internal val state = mutable.asStateFlow()

    init { load() }

    internal fun load() {
        mutable.value = NeedState()
        viewModelScope.launch {
            repository.observe().catch { mutable.value = NeedState(loadingFailed = true) }.collect { needs ->
                mutable.update { if (it.needs?.access == needs.access) it.copy(needs = needs) else NeedState(needs) }
            }
        }
    }

    internal fun change(shown: Needs, change: NeedChange) {
        if (state.value.saving || shown.access != state.value.needs?.access) return
        mutable.update { it.copy(saving = true, saveFailed = false) }
        viewModelScope.launch {
            val saved = try {
                repository.apply(shown, change)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            mutable.update {
                if (it.needs?.access == shown.access) it.copy(saving = false, saveFailed = !saved) else it
            }
        }
    }
}
