package app.vdvoem

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Intent
import app.vdvoem.widget.MediaWidgets
import app.vdvoem.widget.DrawingModule
import app.vdvoem.widget.PhotoModule
import app.vdvoem.widget.WidgetLaunches
import org.koin.core.context.GlobalContext
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.core.view.WindowCompat
import app.vdvoem.core.ui.theme.appBackgroundColor
import app.vdvoem.core.ui.theme.contrastingContentColor
import app.vdvoem.widget.WidgetRefresher

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        requestInternetPermissionIfNeeded()
        requestNotificationsPermissionIfNeeded()
        enableEdgeToEdge()
        if (savedInstanceState == null) openWidget(intent)
        setContent {
            VdvoemApp(platformEffects = { AdaptSystemBars() })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openWidget(intent)
    }

    private fun openWidget(intent: Intent) {
        val photos = when (intent.action) {
            MediaWidgets.OPEN_PHOTO -> true
            MediaWidgets.OPEN_DRAWING -> false
            else -> return
        }
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
        if (id in MediaWidgets.ids(this, photos)) {
            GlobalContext.get().get<WidgetLaunches>().open(if (photos) PhotoModule.route else DrawingModule.route, id)
        }
    }

    /** Вызывается общей оболочкой внутри VdvoemTheme, после применения настроек. */
    @Composable
    private fun AdaptSystemBars() {
        val view = LocalView.current
        val background = appBackgroundColor()
        val darkStatusIcons = contrastingContentColor(background) == Color.Black
        @Suppress("DEPRECATION")
        val navigationBackground = Color(window.navigationBarColor).compositeOver(background)
        val darkNavigationIcons = contrastingContentColor(navigationBackground) == Color.Black
        SideEffect {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = darkStatusIcons
                isAppearanceLightNavigationBars = darkNavigationIcons
            }
        }
    }

    override fun onStop() {
        // Данные могли измениться, пока экран был открыт — обновляем домашние виджеты.
        runCatching { WidgetRefresher.requestRefresh(this) }
        super.onStop()
    }

    /**
     * На части прошивок (HyperOS, VoltageOS и др.) INTERNET выдаётся как обычное
     * чувствительное разрешение и по умолчанию не выдано — просим его явно.
     */
    private fun requestInternetPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val granted = checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestPermissions(arrayOf(Manifest.permission.INTERNET), INTERNET_REQUEST)
        }
    }

    /** Android 13+ показывает уведомления только с явного разрешения. */
    private fun requestNotificationsPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATIONS_REQUEST)
        }
    }

    private companion object {
        const val INTERNET_REQUEST = 1001
        const val NOTIFICATIONS_REQUEST = 1002
    }
}
