package app.vdvoem.widget.photos

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.koin.compose.koinInject

@Composable
fun PhotoScreen(widgetId: Int, modifier: Modifier = Modifier) {
    val widgets = koinInject<PhotoWidgets>()
    val model = viewModel<PhotoViewModel>(key = "photos-$widgetId") { PhotoViewModel(widgets.source) }
    val state by model.state.collectAsStateWithLifecycle()
    var target by rememberSaveable(widgetId) { mutableStateOf(widgetId.coerceAtLeast(0)) }
    var viewer by rememberSaveable(widgetId) { mutableStateOf(widgetId > 0) }
    var replace by rememberSaveable(widgetId) { mutableStateOf<String?>(null) }
    var pickingFor by rememberSaveable(widgetId) { mutableStateOf<Int?>(null) }
    LaunchedEffect(widgetId) {
        if (pickingFor == null) model.open(target, publishedOnly = viewer)
    }
    BackHandler(widgetId > 0 && !viewer && !state.busy) {
        target = widgetId
        model.open(widgetId, publishedOnly = true)
        viewer = true
    }
    fun finish(values: List<String>) {
        val id = pickingFor ?: return
        pickingFor = null
        if (values.isEmpty()) model.open(id) else model.picked(id, values, replace)
        replace = null
    }
    val single = rememberLauncherForActivityResult(remember { PickVisualMedia() }) { finish(listOfNotNull(it?.toString())) }
    val remaining = PHOTO_LIMIT - (state.selection?.album?.photos?.size ?: 0)
    val multiple = rememberLauncherForActivityResult(remember(remaining) {
        PickMultipleVisualMedia(remaining.coerceAtLeast(2))
    }) { values -> finish(values.map { it.toString() }) }
    PhotoContent(
        state = state, viewer = viewer, modifier = modifier,
        settings = { viewer = false; model.open(target) },
        open = { id, key -> target = id; model.open(id, key) },
        retry = { model.open(target, publishedOnly = viewer) }, edit = model::edit,
        pick = { key ->
            replace = key
            pickingFor = target
            val request = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
            try {
                if (key != null || remaining == 1) single.launch(request) else multiple.launch(request)
            } catch (_: Exception) {
                pickingFor = null
                replace = null
                model.pickerFailed()
            }
        }
    )
}
