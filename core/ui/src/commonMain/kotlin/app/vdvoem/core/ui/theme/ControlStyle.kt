package app.vdvoem.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/** Нейтральные цвета контролов и признак их применения вместо цветов Material. */
@Immutable
data class ControlStyle(
    val monochrome: Boolean,
    val container: Color,
    val content: Color
) {
    /** Фон второстепенного выбора и отметки текущего дня. */
    val inactiveContainer: Color get() = content.copy(alpha = 0.06f).compositeOver(container)
    val highlightedContainer: Color get() = content.copy(alpha = 0.12f).compositeOver(container)
}

internal fun controlStyleFor(darkTheme: Boolean, monochrome: Boolean): ControlStyle =
    ControlStyle(
        monochrome = monochrome,
        container = if (darkTheme) Color.Black else Color.White,
        content = if (darkTheme) Color.White else Color.Black
    )

// Без темы приложения компоненты сохраняют стандартное оформление Material.
internal val LocalControlStyle = staticCompositionLocalOf {
    controlStyleFor(darkTheme = false, monochrome = false)
}

@Composable
fun controlStyle(): ControlStyle = LocalControlStyle.current
