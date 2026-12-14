@file:OptIn(kotlin.time.ExperimentalTime::class)

package app.vdvoem.feature.mood

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.plusDays
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn

internal data class MoodSession(
    val access: PreferenceAccess,
    val today: MoodDay,
    val history: List<MoodDay>
)

internal fun MoodFeed.session(date: LocalDate) = MoodSession(
    access, days.firstOrNull { it.date == date } ?: MoodDay(date, null, null), days.filter { it.date != date }
)

internal data class MoodState(
    val session: MoodSession? = null,
    val loadingFailed: Boolean = false,
    val saving: Boolean = false,
    val writeFailed: Boolean = false
)

private val localDays = flow {
    while (true) {
        val zone = TimeZone.currentSystemDefault()
        val today = Dates.today(zone)
        emit(today)
        val midnight = today.plusDays(1).atStartOfDayIn(zone).toEpochMilliseconds()
        delay((midnight - currentTimeMillis()).coerceAtLeast(1_000L))
    }
}

class MoodViewModel(private val repository: MoodRepository) : ViewModel() {
    private val retry = MutableStateFlow(0)
    private val saving = MutableStateFlow(false)
    private val writeFailed = MutableStateFlow(false)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val content = retry.flatMapLatest {
        combine(repository.observe(), localDays) { feed, date -> MoodState(session = feed.session(date)) }
            .catch { emit(MoodState(loadingFailed = true)) }
    }

    internal val state = combine(content, saving, writeFailed) { data, busy, failed ->
        data.copy(saving = busy, writeFailed = failed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), MoodState())

    internal fun reload() {
        retry.value++
    }

    internal fun mark(session: MoodSession, mood: Mood) {
        val date = Dates.today()
        if (date != session.today.date) reload()
        write { repository.mark(session.access, date, mood) }
    }

    internal fun edit(
        access: PreferenceAccess, entry: MoodEntry, mood: Mood, comment: String
    ) = write { repository.edit(access, entry, mood, comment) }

    internal fun delete(access: PreferenceAccess, entry: MoodEntry) = write { repository.remove(access, entry) }

    internal fun clearError() { writeFailed.value = false }

    private fun write(operation: suspend () -> Boolean) {
        if (!saving.compareAndSet(expect = false, update = true)) return
        writeFailed.value = false
        viewModelScope.launch {
            try {
                writeFailed.value = !operation()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                writeFailed.value = true
            } finally {
                saving.value = false
            }
        }
    }
}
