package app.vdvoem

import android.Manifest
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
import androidx.lifecycle.lifecycleScope
import app.vdvoem.core.sync.SyncSettingsStore
import app.vdvoem.core.ui.theme.appBackgroundColor
import app.vdvoem.core.ui.theme.contrastingContentColor
import app.vdvoem.widget.WidgetRefresher
import app.vdvoem.push.PushService
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {

    private val syncSettings: SyncSettingsStore by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        requestStartupPermissions()
        enableEdgeToEdge()
        setContent {
            VdvoemApp(platformEffects = { AdaptSystemBars() })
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

    override fun onResume() {
        super.onResume()
        // Запуск из Application мог быть запрещён в фоне. При возврате настройки
        // пары не меняются, поэтому наблюдатель сам попытку не повторит.
        lifecycleScope.launch {
            val settings = syncSettings.current()
            if (settings.isConfigured && settings.enabled && lifecycle.currentState.isAtLeast(
                    androidx.lifecycle.Lifecycle.State.STARTED
                )) runCatching { PushService.start(this@MainActivity) }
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
    private fun requestStartupPermissions() {
        // Android игнорирует второй одновременный запрос разрешений.
        val missing = buildList {
            add(Manifest.permission.INTERNET)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), STARTUP_REQUEST)
    }

    private companion object {
        const val STARTUP_REQUEST = 1001
    }
}
