package app.vdvoem.widget.photos

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt

private const val COPY_EDGE = 1280
private const val FRAME_EDGE = 768

internal fun photoSample(width: Int, height: Int, edge: Int): Int {
    require(width > 0 && height > 0 && edge > 0)
    var sample = 1
    while (maxOf(width, height).toLong() > edge.toLong() * sample * 2) sample *= 2
    return sample
}

internal data class Orientation(val degrees: Int, val mirror: Boolean)

// Отражение относительно вертикальной оси применяется после поворота.
internal fun orientation(exif: Int) = when (exif) {
    2 -> Orientation(0, true)
    3 -> Orientation(180, false)
    4 -> Orientation(180, true)
    5 -> Orientation(90, true)
    6 -> Orientation(90, false)
    7 -> Orientation(270, true)
    8 -> Orientation(270, false)
    else -> Orientation(0, false)
}

internal data class Placement(val left: Float, val top: Float, val width: Float, val height: Float)

internal fun place(w: Int, h: Int, width: Int, height: Int, crop: Boolean): Placement {
    val sx = width.toFloat() / w
    val sy = height.toFloat() / h
    val scale = if (crop) maxOf(sx, sy) else minOf(sx, sy)
    return Placement((width - w * scale) / 2, (height - h * scale) / 2, w * scale, h * scale)
}

internal class PhotoImages(private val directory: File, private val resolver: ContentResolver) {
    fun save(source: String): String? = safeDecode {
        val uri = Uri.parse(source)
        require(uri.scheme == ContentResolver.SCHEME_CONTENT)
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, info) }
        val options = BitmapFactory.Options().apply {
            inSampleSize = photoSample(info.outWidth, info.outHeight, COPY_EDGE)
        }
        val exif = try {
            resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        } catch (_: IOException) { null }
        val rotation = orientation(exif ?: 1)
        val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: return@safeDecode null
        try {
            val factor = minOf(1f, COPY_EDGE.toFloat() / maxOf(raw.width, raw.height))
            val matrix = Matrix().apply {
                setRotate(rotation.degrees.toFloat())
                postScale(if (rotation.mirror) -factor else factor, factor)
            }
            val copy = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            try {
                directory.mkdirs()
                val key = UUID.randomUUID().toString()
                file(key).outputStream().use { check(copy.compress(Bitmap.CompressFormat.JPEG, 88, it)) }
                key
            } finally {
                if (copy !== raw) copy.recycle()
            }
        } finally {
            raw.recycle()
        }
    }

    private fun file(key: String): File {
        require(UUID.fromString(key).toString() == key)
        return File(directory, "$key.jpg")
    }

    fun clean(library: PhotoLibrary) {
        val keep = library.albums.values.flatMap { it.photos }.toSet()
        directory.listFiles()?.filter { it.extension == "jpg" && it.nameWithoutExtension !in keep }
            ?.forEach { it.delete() }
    }

    fun read(key: String, edge: Int = COPY_EDGE): Bitmap? = safeDecode {
        val path = file(key).path
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, info)
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
            inSampleSize = photoSample(info.outWidth, info.outHeight, edge)
        })
    }

    fun frame(key: String, width: Int, height: Int, crop: Boolean): Bitmap? = safeDecode {
        require(width > 0 && height > 0)
        val factor = minOf(1f, FRAME_EDGE.toFloat() / maxOf(width, height))
        val w = (width * factor).roundToInt().coerceAtLeast(1)
        val h = (height * factor).roundToInt().coerceAtLeast(1)
        val bitmap = read(key, maxOf(w, h)) ?: return@safeDecode null
        try {
            val box = place(bitmap.width, bitmap.height, w, h, crop)
            val rect = RectF(box.left, box.top, box.left + box.width, box.top + box.height)
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                Canvas(it).drawBitmap(bitmap, null, rect, Paint(Paint.FILTER_BITMAP_FLAG))
            }
        } finally {
            bitmap.recycle()
        }
    }

    private inline fun <T> safeDecode(block: () -> T?): T? = try {
        block()
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}
