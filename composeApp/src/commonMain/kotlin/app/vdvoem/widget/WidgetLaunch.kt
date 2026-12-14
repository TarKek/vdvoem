package app.vdvoem.widget

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/** The host delivers only a route and a widget instance, never a URI or private content. */
data class WidgetLaunch(val route: String, val widgetId: Int)

class WidgetLaunches {
    private val requests = Channel<WidgetLaunch>(Channel.CONFLATED)
    val events = requests.receiveAsFlow()
    fun open(route: String, widgetId: Int) { requests.trySend(WidgetLaunch(route, widgetId)) }
}

val LocalWidgetInstance = staticCompositionLocalOf { -1 }
