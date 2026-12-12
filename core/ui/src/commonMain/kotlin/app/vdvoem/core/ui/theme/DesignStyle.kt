package app.vdvoem.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

internal val LocalModernDesign = staticCompositionLocalOf { true }

/** Выбор компоновки и базовых токенов; ручные настройки оформления имеют приоритет. */
@Composable
fun modernDesignEnabled(): Boolean = LocalModernDesign.current
