package app.vdvoem

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.settings.ThemeMode
import app.vdvoem.core.sync.RealtimeSync
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.AdaptiveContainerContent
import app.vdvoem.core.ui.theme.appBackgroundColor
import app.vdvoem.core.ui.theme.contrastingContentColor
import app.vdvoem.ui.VdvoemRoot
import app.vdvoem.feature.settings.SettingsViewModel
import app.vdvoem.widget.WidgetRefresher
import org.koin.androidx.compose.koinViewModel
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

class MainActivity : ComponentActivity(), KoinComponent {

    /** «Живая» синхронизация, пока экран виден; создаётся лениво из Koin. */
    private val realtimeSync: RealtimeSync by lazy { get() }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        requestInternetPermissionIfNeeded()
        requestNotificationsPermissionIfNeeded()
        enableEdgeToEdge()
        setContent {
            val settingsViewModel: SettingsViewModel = koinViewModel()
            val settings by settingsViewModel.state.collectAsStateWithLifecycle()

            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            VdvoemTheme(
                darkTheme = darkTheme,
                dynamicColor = settings.dynamicColor,
                appearance = settings.appearance
            ) {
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
                AdaptiveContainerContent(background = appBackgroundColor()) {
                    VdvoemRoot(settingsViewModel = settingsViewModel)
                }
            }
        }
    }

    /**
     * Цикл «живой» синхронизации живёт только пока экран виден: в фоне его нет,
     * там работает обычный WorkManager-воркер.
     */
    override fun onStart() {
        super.onStart()
        runCatching { realtimeSync.start() }
    }

    override fun onStop() {
        runCatching { realtimeSync.stop() }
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
