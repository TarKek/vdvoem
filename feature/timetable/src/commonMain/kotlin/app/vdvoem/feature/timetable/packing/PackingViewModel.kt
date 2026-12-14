package app.vdvoem.feature.timetable.packing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class PackingDraft(
    val details: PackingDetails, val revision: PackingRevision?, val device: String, val pair: String,
    val originalDate: LocalDate = details.date
)

internal data class PackingState(
    val feed: PackingFeed? = null,
    val draft: PackingDraft? = null,
    val selected: LocalDate? = null,
    val saving: Boolean = false,
    val error: PackingError? = null
)

internal class PackingViewModel(
    private val repository: PackingRepository, private val handle: SavedStateHandle
) : ViewModel() {
    private val ui = MutableStateFlow(PackingState())
    val state = ui.asStateFlow()
    private var subscription: Job? = null

    init { retry() }

    fun retry() {
        subscription?.cancel()
        ui.value = PackingState(selected = selectedDate())
        subscription = viewModelScope.launch {
            try {
                repository.observe().collect { feed ->
                    val old = ui.value
                    if (old.feed?.access == feed.access) {
                        ui.value = old.copy(feed = feed)
                    } else {
                        val draft = handle.get<String>(KEY)?.let { raw ->
                            runCatching { Json.decodeFromString<PackingDraft>(raw) }.getOrNull()
                        }?.takeIf { it.device == feed.access.ownerDeviceId && it.pair == feed.access.pairId }
                        if (draft == null) handle.remove<String>(KEY)
                        ui.value = PackingState(feed, draft, selectedDate())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ui.value = PackingState(error = PackingError.READ)
            }
        }
    }

    private fun selectedDate() = handle.get<String>(DATE)?.let { LocalDate.parse(it) }

    fun select(date: LocalDate?) {
        handle[DATE] = date?.toString()
        ui.value = ui.value.copy(selected = date)
    }

    fun edit(details: PackingDetails?, revision: PackingRevision? = ui.value.draft?.revision) {
        val access = ui.value.feed?.access ?: return
        if (ui.value.saving) return
        val draft = details?.let {
            PackingDraft(it, revision, access.ownerDeviceId, access.pairId, ui.value.draft?.originalDate ?: it.date)
        }
        handle[KEY] = draft?.let { Json.encodeToString(it) }
        ui.value = ui.value.copy(draft = draft, error = null)
    }

    fun mark(item: PackingItem) = write { repository.mark(it, item.revision, !item.mine) }

    fun save() {
        val draft = ui.value.draft ?: return
        write(moveTo = draft.details.date.takeIf { it != draft.originalDate }) {
            repository.save(it, draft.revision, draft.details)
        }
    }

    fun delete() {
        val revision = ui.value.draft?.revision ?: return
        write { repository.remove(it, revision) }
    }

    private fun write(moveTo: LocalDate? = null, block: suspend (PreferenceAccess) -> PackingError?) {
        val access = ui.value.feed?.access ?: return
        if (ui.value.saving) return
        ui.value = ui.value.copy(saving = true, error = null)
        viewModelScope.launch {
            val error = try {
                block(access)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                PackingError.WRITE
            }
            if (ui.value.feed?.access != access) return@launch
            ui.value = ui.value.copy(saving = false, error = error)
            if (error == null) {
                if (moveTo != null) select(moveTo)
                edit(null)
            }
        }
    }

    private companion object {
        const val KEY = "packing.draft"
        const val DATE = "packing.date"
    }
}
