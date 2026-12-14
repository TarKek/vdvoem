package app.vdvoem.ci

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.vdvoem.MainActivity
import app.vdvoem.R
import app.vdvoem.widget.*
import app.vdvoem.widget.drawing.renderDrawing
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A disposable Android host. No launcher layout or personal images are used. */
class MediaWidgetDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun bindResizeUpdateAndOpen() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("mediaWidgets") == "1")
        check(context.packageName == "app.vdvoem.kmpqa")
        val manager = AppWidgetManager.getInstance(context)
        val device = UiDevice.getInstance(instrumentation)
        val host = AppWidgetHost(context, 16045)
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
        val drawing = requireNotNull(renderDrawing("""{"v":1,"bg":0,"ink":"ABACAAAA____"}""", 320))
        assertNotEquals(drawing.getPixel(160, 160), drawing.getPixel(160, 10))
        assertNull(renderDrawing("""{"v":1,"bg":0,"ink":"not-valid"}""", 320))
        try {
            host.startListening()
            for (photos in listOf(false, true)) {
                val component = ComponentName(context, if (photos) PhotoWidgetReceiver::class.java else DrawingWidgetReceiver::class.java)
                val id = host.allocateAppWidgetId()
                assertTrue("Bind $component", manager.bindAppWidgetIdIfAllowed(id, component))
                val info = requireNotNull(manager.getAppWidgetInfo(id))
                assertEquals(component, info.provider)
                lateinit var view: AppWidgetHostView
                instrumentation.runOnMainSync { view = host.createView(activity, id, info) }
                manager.updateAppWidgetOptions(id, Bundle().apply {
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 150)
                })
                runBlocking { MediaWidgets.refresh(context, photos, intArrayOf(id)) }
                await { view.findViewById<View>(R.id.media_widget_container)?.hasOnClickListeners() == true }
                val frame = if (photos) Bitmap.createScaledBitmap(drawing, 160, 160, true) else drawing
                manager.updateAppWidget(id, MediaWidgets.views(context, id, photos, frame))
                await { view.findViewById<ImageView>(R.id.media_widget_image)?.drawable != null }
                manager.updateAppWidget(id, MediaWidgets.views(context, id, photos, null))
                await { view.findViewById<ImageView>(R.id.media_widget_image)?.visibility == View.GONE &&
                    view.findViewById<ImageView>(R.id.media_widget_image)?.drawable == null }
                instrumentation.runOnMainSync { assertTrue(view.findViewById<View>(R.id.media_widget_container).performClick()) }
                val title = context.getString(if (photos) R.string.photos_widget_label else R.string.drawing_widget_label)
                assertTrue(title, device.wait(Until.hasObject(By.text(title)), 8000))
                host.deleteAppWidgetId(id)
            }
        } finally {
            host.stopListening()
            host.deleteHost()
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun await(predicate: () -> Boolean) = runBlocking {
        withTimeout(6000) {
            var ready = false
            while (!ready) {
                instrumentation.runOnMainSync { ready = predicate() }
                if (!ready) delay(80)
            }
        }
    }
}
