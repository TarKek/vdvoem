package app.vdvoem.widget.photos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal enum class PhotoError { PICKER, IMPORT, STORAGE }

internal data class PhotoState(
    val selection: Selection? = null,
    val busy: Boolean = false,
    val error: PhotoError? = null
)

internal class PhotoViewModel(private val source: PhotoSource) : ViewModel() {
    private val mutable = MutableStateFlow(PhotoState())
    val state = mutable.asStateFlow()

    fun open(id: Int, photo: String? = null, publishedOnly: Boolean = false) = update(id, photo, publishedOnly)

    fun edit(change: PhotoEdit) {
        val id = state.value.selection?.id ?: return
        val preview = if (change is PhotoEdit.Scale) state.value.selection?.key else null
        update(id, preview) {
            source.edit(id, change)
            true
        }
    }

    fun picked(id: Int, sources: List<String>, replace: String?) {
        if (sources.isNotEmpty()) update(id) { source.importPhotos(id, sources, replace) }
    }

    fun pickerFailed() {
        mutable.value = state.value.copy(error = PhotoError.PICKER)
    }

    private fun update(id: Int, photo: String? = null, publishedOnly: Boolean = false, action: suspend () -> Boolean = { true }) {
        if (state.value.busy) return
        mutable.value = PhotoState(state.value.selection?.takeIf { !publishedOnly && it.id == id }, busy = true)
        viewModelScope.launch {
            try {
                val success = action()
                mutable.value = PhotoState(source.select(id, photo, publishedOnly), error = if (success) null else PhotoError.IMPORT)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutable.value = state.value.copy(busy = false, error = PhotoError.STORAGE)
            }
        }
    }
}
