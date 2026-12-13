package app.vdvoem.feature.timetable

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberHomeworkPhotoPicker(
    limit: Int,
    onResult: (photos: List<String>, failed: Boolean) -> Unit
): () -> Unit {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val report by rememberUpdatedState(onResult)
    fun process(uris: List<Uri>) {
        scope.launch {
            val photos = withContext(Dispatchers.IO) {
                uris.take(limit).mapNotNull { uri ->
                    ensureActive()
                    runCatching { resolver.readPhoto(uri) }.getOrNull()
                }
            }
            report(photos, photos.size != uris.size)
        }
    }
    val single = rememberLauncherForActivityResult(remember { PickVisualMedia() }) { process(listOfNotNull(it)) }
    val contract = remember(limit) { PickMultipleVisualMedia(limit.coerceAtLeast(2)) }
    val multiple = rememberLauncherForActivityResult(contract) { process(it) }
    return {
        val request = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
        try {
            if (limit == 1) single.launch(request) else multiple.launch(request)
        } catch (_: Exception) {
            report(emptyList(), true)
        }
    }
}

private fun ContentResolver.readPhoto(uri: Uri): String? {
    val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, info) }
    val longest = maxOf(info.outWidth, info.outHeight)
    if (info.outWidth <= 0 || info.outHeight <= 0) return null
    val orientation = runCatching {
        openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
    }.getOrNull()
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (longest / inSampleSize > PHOTO_EDGE * 3 / 2) inSampleSize *= 2
    }
    val original = openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
    var scaled: Bitmap? = null
    var lastEdge = 0
    try {
        return encodeHomeworkPhoto { edge, quality ->
            if (edge != lastEdge) {
                if (scaled !== original) scaled?.recycle()
                val width = original.width
                val height = original.height
                val factor = (edge.toFloat() / maxOf(width, height)).coerceAtMost(1f)
                val matrix = Matrix().apply {
                    setScale((width * factor).roundToInt().coerceAtLeast(1).toFloat() / width,
                        (height * factor).roundToInt().coerceAtLeast(1).toFloat() / height)
                    when (orientation) {
                        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                        ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                        ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                        ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                        ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                        ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
                        ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(90f); postScale(1f, -1f) }
                    }
                }
                scaled = Bitmap.createBitmap(original, 0, 0, width, height, matrix, true)
                lastEdge = edge
            }
            val bytes = ByteArrayOutputStream()
            if (scaled?.compress(Bitmap.CompressFormat.JPEG, quality, bytes) == true) bytes.toByteArray() else null
        }
    } finally {
        if (scaled !== original) scaled?.recycle()
        original.recycle()
    }
}
