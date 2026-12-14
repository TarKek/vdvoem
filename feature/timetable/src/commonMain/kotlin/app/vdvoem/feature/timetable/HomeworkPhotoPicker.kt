package app.vdvoem.feature.timetable

import androidx.compose.runtime.Composable
import kotlin.io.encoding.Base64

/** Пустой список без ошибки означает отмену системного выбора. */
@Composable
internal expect fun rememberHomeworkPhotoPicker(
    limit: Int,
    onResult: (photos: List<String>, failed: Boolean) -> Unit
): () -> Unit

/** Сначала сохраняем разрешение страницы с текстом, затем уменьшаем его для шумных снимков. */
internal fun encodeHomeworkPhoto(jpeg: (edge: Int, quality: Int) -> ByteArray?): String? {
    for (edge in listOf(PHOTO_EDGE, 1200, 900, 640)) {
        for (quality in listOf(85, 70, 55)) {
            val bytes = jpeg(edge, quality) ?: return null
            if (bytes.size in 1..JPEG_BYTES) return Base64.encode(bytes)
        }
    }
    return null
}
