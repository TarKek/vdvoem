package app.vdvoem.widget.photos

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlin.random.Random

internal const val PHOTO_LIMIT = 20
internal val intervals = listOf(0, 30, 60, 120, 360, 720, 1440)

/** Только ключи локальных копий. URI выбора не должны пережить импорт. */
@Serializable
internal data class Album(
    val photos: List<String> = emptyList(),
    val minutes: Int = 60,
    val shuffled: Boolean = false,
    val crop: Boolean = true,
    val start: Long = 0,
    val first: Int = 0,
    val seed: Int = 0
) {
    fun current(now: Long): String? {
        if (photos.isEmpty()) return null
        val elapsed = (now - start).coerceAtLeast(0)
        val steps = if (minutes > 0) elapsed / (minutes * 60_000L) else 0L
        val offset = (steps % photos.size).toInt()
        val index = first.coerceIn(photos.indices)
        if (!shuffled || offset == 0) return photos[(index + offset) % photos.size]
        // Стабильный круг без пропусков и повторов при перезапуске процесса.
        return photos.filterIndexed { i, _ -> i != index }.shuffled(Random(seed))[offset - 1]
    }

    fun restart(at: String?, now: Long) = copy(
        first = photos.indexOfFirst { it == at }.coerceAtLeast(0), start = now, seed = Random.nextInt()
    )

    fun edit(change: PhotoEdit, now: Long): Album = when (change) {
        is PhotoEdit.Scale -> copy(crop = change.crop)
        is PhotoEdit.Interval -> {
            require(change.minutes in intervals)
            copy(minutes = change.minutes).restart(change.at, now)
        }
        is PhotoEdit.Order -> copy(shuffled = change.shuffle).restart(change.at, now)
        is PhotoEdit.Show -> restart(change.at, now)
        is PhotoEdit.Remove -> if (change.at !in photos) this else {
            val remaining = photos - change.at
            val keep = current(now)?.takeIf { it in remaining }
            copy(photos = remaining).restart(keep ?: remaining.getOrNull(photos.indexOf(change.at)), now)
        }
        PhotoEdit.Reset -> Album()
    }
}

internal sealed interface PhotoEdit {
    data class Scale(val crop: Boolean) : PhotoEdit
    data class Interval(val minutes: Int, val at: String?) : PhotoEdit
    data class Order(val shuffle: Boolean, val at: String?) : PhotoEdit
    data class Show(val at: String) : PhotoEdit
    data class Remove(val at: String) : PhotoEdit
    data object Reset : PhotoEdit
}

@Serializable
internal data class PhotoLibrary(
    val albums: Map<Int, Album> = emptyMap(),
    val shown: Map<Int, String> = emptyMap()
) {
    fun album(id: Int) = albums[id] ?: albums[0] ?: Album()

    fun selected(id: Int, requested: String?, now: Long, publishedOnly: Boolean = false): String? {
        val album = album(id)
        if (publishedOnly) return shown[id]?.takeIf { it in album.photos }
        return (requested ?: shown[id] ?: album.current(now))?.takeIf { it in album.photos }
    }

    fun <T : Any> render(id: Int, now: Long, decode: (String) -> T?): Pair<String, T>? {
        val album = album(id)
        val next = album.current(now) ?: return null
        return (listOf(next) + album.photos).distinct().firstNotNullOfOrNull { name ->
            decode(name)?.let { name to it }
        }
    }

    fun replace(id: Int, value: Album?): PhotoLibrary {
        val updated = if (value == null) albums - id else albums + (id to value)
        val next = copy(albums = updated)
        return next.copy(shown = shown.filter { (widget, key) -> key in next.album(widget).photos })
    }

    fun deleted(id: Int) = copy(albums = albums - id, shown = shown - id)

    fun <T : Any> publishOrClear(id: Int, frame: Pair<String, T>?, send: (T?) -> Unit): PhotoLibrary = try {
        publish(id, frame, send)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Обе попытки проходят под одной блокировкой. Если и пустой кадр отклонён,
        // launcher продолжает показывать предыдущее фото.
        if (frame == null) this else try {
            publish(id, null, send)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            this
        }
    }

    fun <T : Any> publish(id: Int, frame: Pair<String, T>?, send: (T?) -> Unit): PhotoLibrary {
        send(frame?.second)
        val key = frame?.first
        if (shown[id] == key) return this
        return copy(shown = if (key == null) shown - id else shown + (id to key))
    }
}

internal data class Selection(
    val id: Int,
    val ids: List<Int>,
    val album: Album,
    val customized: Boolean,
    val key: String?,
    val image: ImageBitmap?
)

/** Будущий альбом может предоставлять снимки по тем же непрозрачным ключам. */
internal interface PhotoSource {
    suspend fun select(id: Int, key: String? = null, publishedOnly: Boolean = false): Selection
    suspend fun edit(id: Int, change: PhotoEdit)
    suspend fun importPhotos(id: Int, sources: List<String>, replace: String?): Boolean
}
