@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.vdvoem.feature.timetable

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.vdvoem.core.ui.components.VdvoemFilledTonalIconButton
import app.vdvoem.core.ui.components.VdvoemSurface
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.timetable.resources.*
import app.vdvoem.feature.timetable.resources.Res as R
import kotlin.io.encoding.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@Composable
internal fun HomeworkPhotos(photos: List<String>, remove: ((Int) -> Unit)? = null) {
    if (photos.isEmpty()) return
    var index by rememberSaveable { mutableIntStateOf(-1) }
    // Миниатюра и просмотр используют одно изображение. В списке заданий фото не декодируются.
    val images = photos.map { rememberHomeworkPhoto(it) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        images.forEachIndexed { i, image ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                VdvoemSurface(onClick = { index = i }, modifier = Modifier.size(VdvoemSizes.avatarXl),
                    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Photo(image.value, stringResource(R.string.homework_photo, i + 1, photos.size), thumbnail = true)
                }
                if (remove != null) VdvoemFilledTonalIconButton(onClick = { remove(i) }) {
                    Icon(Icons.Filled.Close, stringResource(R.string.homework_remove_photo, i + 1))
                }
            }
        }
    }
    if (index in photos.indices) Dialog(
        onDismissRequest = { index = -1 }, properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        VdvoemSurface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(VdvoemSpacing.sm),
                horizontalAlignment = Alignment.CenterHorizontally) {
                val title = stringResource(R.string.homework_photo, index + 1, photos.size)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    VdvoemFilledTonalIconButton(onClick = { index = -1 }) {
                        Icon(Icons.Filled.Close, stringResource(R.string.homework_close))
                    }
                }
                var zoom by remember(index) { mutableFloatStateOf(1f) }
                var offset by remember(index) { mutableStateOf(Offset.Zero) }
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerInput(index) {
                    detectTransformGestures { _, pan, scale, _ ->
                        zoom = (zoom * scale).coerceIn(1f, 5f)
                        val x = size.width * (zoom - 1) / 2
                        val y = size.height * (zoom - 1) / 2
                        offset = Offset((offset.x + pan.x).coerceIn(-x, x), (offset.y + pan.y).coerceIn(-y, y))
                    }
                }) {
                    Photo(images[index].value, title, thumbnail = false, modifier = Modifier.graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = offset.x
                        translationY = offset.y
                    })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                    VdvoemFilledTonalIconButton(onClick = { index-- }, enabled = index > 0) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.homework_previous))
                    }
                    VdvoemFilledTonalIconButton(onClick = { zoom = 1f; offset = Offset.Zero }, enabled = zoom > 1f) {
                        Icon(Icons.Filled.ZoomOut, stringResource(R.string.homework_zoom_out))
                    }
                    VdvoemFilledTonalIconButton(onClick = { zoom = (zoom + 1).coerceAtMost(5f) }, enabled = zoom < 5f) {
                        Icon(Icons.Filled.ZoomIn, stringResource(R.string.homework_zoom_in))
                    }
                    VdvoemFilledTonalIconButton(onClick = { index++ }, enabled = index < photos.lastIndex) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.homework_next))
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberHomeworkPhoto(encoded: String): State<Result<ImageBitmap>?> {
    val image = remember(encoded) { mutableStateOf<Result<ImageBitmap>?>(null) }
    LaunchedEffect(encoded) {
        image.value = withContext(Dispatchers.Default) {
            runCatching { Base64.decode(encoded).decodeToImageBitmap() }
        }
    }
    return image
}

@Composable
private fun Photo(image: Result<ImageBitmap>?, description: String, thumbnail: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            image == null -> CircularProgressIndicator()
            image.isSuccess -> Image(image.getOrThrow(), description, Modifier.fillMaxSize(),
                contentScale = if (thumbnail) ContentScale.Crop else ContentScale.Fit)
            else -> Icon(Icons.Filled.BrokenImage, stringResource(R.string.homework_photo_unavailable))
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeworkPhotosPreview() {
    VdvoemTheme { HomeworkPhotos(listOf("unavailable"), {}) }
}
