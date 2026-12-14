package app.vdvoem.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import app.vdvoem.MainActivity
import app.vdvoem.R
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.widget.drawing.receivedDrawing
import app.vdvoem.widget.drawing.renderDrawing
import app.vdvoem.widget.photos.PhotoWidgets
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.context.GlobalContext
import kotlin.math.roundToInt

class DrawingWidgetReceiver : MediaWidgetReceiver(false)
class PhotoWidgetReceiver : MediaWidgetReceiver(true)

abstract class MediaWidgetReceiver(private val photos: Boolean) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        receive { MediaWidgets.refresh(context, photos, ids) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        onUpdate(context, manager, intArrayOf(id))

    override fun onDeleted(context: Context, ids: IntArray) {
        if (photos) receive {
            val store = GlobalContext.get().get<PhotoWidgets>()
            ids.forEach { store.deleteWidget(it) }
        }
    }

    private fun receive(action: suspend () -> Unit) {
        val pending = goAsync()
        MediaWidgets.scope.launch {
            try {
                withTimeoutOrNull(8_000) { action() }
            } finally {
                pending.finish()
            }
        }
    }
}

object MediaWidgets {
    const val OPEN_PHOTO = "app.vdvoem.widget.PHOTO"
    const val OPEN_DRAWING = "app.vdvoem.widget.DRAWING"
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val photoLock = Mutex()
    private val drawingLock = Mutex()

    fun ids(context: Context, photos: Boolean): IntArray = AppWidgetManager.getInstance(context)
        .getAppWidgetIds(ComponentName(context, if (photos) PhotoWidgetReceiver::class.java else DrawingWidgetReceiver::class.java))

    fun request(context: Context, photos: Boolean) {
        scope.launch { refresh(context, photos, ids(context, photos)) }
    }

    internal suspend fun refresh(context: Context, photos: Boolean, ids: IntArray) {
        if (ids.isEmpty()) return
        val manager = AppWidgetManager.getInstance(context)
        val lock = if (photos) photoLock else drawingLock
        lock.withLock {
            for (id in ids) {
                fun publish(image: Bitmap?) = manager.updateAppWidget(id, views(context, id, photos, image))
                try {
                    val (width, height) = frameSize(context, manager.getAppWidgetOptions(id))
                    if (photos) {
                        GlobalContext.get().get<PhotoWidgets>().publishFrame(id, width, height, ::publish)
                    } else {
                        val feed = GlobalContext.get().get<PairEntryRepository>().observe("drawing", "drawingHidden").first()
                        publish(receivedDrawing(feed)?.let { renderDrawing(it, minOf(width, height)) })
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A full replacement clears stale media in the host even if the file is missing.
                    runCatching { publish(null) }
                }
            }
        }
    }

    private fun frameSize(context: Context, options: Bundle): Pair<Int, Int> {
        val portrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val w = options.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 180).coerceAtLeast(1)
        val h = options.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180).coerceAtLeast(1)
        // Bound one ARGB frame to 1.57 MiB and keep the host's aspect ratio.
        val scale = minOf(context.resources.displayMetrics.density, 640f / maxOf(w, h))
        return (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
    }

    internal fun views(context: Context, id: Int, photos: Boolean, image: Bitmap?): RemoteViews {
        val open = Intent(context, MainActivity::class.java)
            .setAction(if (photos) OPEN_PHOTO else OPEN_DRAWING)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return RemoteViews(context.packageName, R.layout.media_widget).apply {
            setOnClickPendingIntent(R.id.media_widget_container, tap)
            setViewVisibility(R.id.media_widget_empty, if (image == null) View.VISIBLE else View.GONE)
            setTextViewText(R.id.media_widget_empty, context.getString(if (photos) R.string.photos_widget_empty else R.string.drawing_widget_empty))
            setViewVisibility(R.id.media_widget_image, if (image == null) View.GONE else View.VISIBLE)
            setImageViewBitmap(R.id.media_widget_image, image)
            setContentDescription(R.id.media_widget_image, context.getString(if (photos) R.string.photos_widget_label else R.string.drawing_widget_label))
        }
    }
}
