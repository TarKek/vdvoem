package app.vdvoem.feature.bingo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.time.Dates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class BingoState(
    val access: PreferenceAccess? = null,
    val boards: Map<String, Board> = emptyMap(),
    val today: LocalDate = Dates.today(),
    val failed: Boolean = false,
    val saving: Boolean = false,
    val writeFailed: Boolean = false
) {
    val current = today.toString().take(7)
    val next = today.plus(DatePeriod(months = 1)).toString().take(7)
}

class BingoViewModel(private val repository: PairEntryRepository) : ViewModel() {
    private val retry = MutableStateFlow(0)
    private val busy = MutableStateFlow(false)
    private val error = MutableStateFlow(false)
    private val days = flow {
        while (true) {
            emit(Dates.today())
            delay(60_000L)
        }
    }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val content = retry.flatMapLatest {
        combine(repository.observe(ROOT, CELL).map { BingoState(it.access, it.boards()) }, days) { feed, date ->
            feed.copy(today = date)
        }.catch { emit(BingoState(failed = true)) }
    }
    internal val state = combine(content, busy, error) { feed, saving, failed ->
        feed.copy(saving = saving, writeFailed = failed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), BingoState())

    internal fun reload() { retry.value++ }
    internal fun clearError() { error.value = false }

    internal fun create(access: PreferenceAccess, seed: BingoSeed) = write {
        seed.month !in state.value.boards && repository.save(ROOT, randomUuid(), Json.encodeToString(seed), true, access)
    }

    internal fun update(access: PreferenceAccess, board: Board, cell: BingoCell) = write {
        val current = state.value.boards[board.month]
        current != null && current.id == board.id && current.cells[cell.index] == board.cells[cell.index] &&
            repository.save(CELL, randomUuid(), Json.encodeToString(cell), true, access, board.id)
    }

    private fun write(save: suspend () -> Boolean) {
        if (!busy.compareAndSet(false, true)) return
        error.value = false
        viewModelScope.launch {
            try {
                error.value = !save()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                error.value = true
            } finally {
                busy.value = false
            }
        }
    }
}
