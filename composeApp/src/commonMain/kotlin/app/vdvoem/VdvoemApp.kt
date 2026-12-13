package app.vdvoem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.settings.ThemeMode
import app.vdvoem.core.sync.RealtimeSync
import app.vdvoem.core.ui.theme.AdaptiveContainerContent
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.appBackgroundColor
import app.vdvoem.feature.settings.SettingsViewModel
import app.vdvoem.ui.VdvoemRoot
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

/** Общая оболочка Android и iOS; экземпляр настроек один для темы и навигации. */
@Composable
fun VdvoemApp(platformEffects: @Composable () -> Unit = {}) {
    val settingsViewModel: SettingsViewModel = koinViewModel()
    val settings by settingsViewModel.state.collectAsStateWithLifecycle()
    val darkTheme = when (settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val realtimeSync: RealtimeSync = koinInject()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, realtimeSync) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> realtimeSync.start()
                Lifecycle.Event.ON_STOP -> realtimeSync.stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) realtimeSync.start()
        onDispose {
            lifecycle.removeObserver(observer)
            realtimeSync.stop()
        }
    }
    VdvoemTheme(
        darkTheme = darkTheme,
        dynamicColor = settings.dynamicColor,
        appearance = settings.appearance
    ) {
        platformEffects()
        AdaptiveContainerContent(background = appBackgroundColor()) {
            VdvoemRoot(settingsViewModel = settingsViewModel)
        }
    }
}
