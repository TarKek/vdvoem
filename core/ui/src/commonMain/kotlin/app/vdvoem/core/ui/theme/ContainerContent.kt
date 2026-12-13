package app.vdvoem.core.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

internal val LocalContainerBackgroundColor = staticCompositionLocalOf { Color.Unspecified }

/** Фактическая подложка ближайшего контейнера или фон экрана за его пределами. */
@Composable
fun containerBackgroundColor(): Color =
    LocalContainerBackgroundColor.current.let {
        if (it == Color.Unspecified) appBackgroundColor() else it
    }

/** Адаптирует содержимое к подложке, сохраняя пользовательские цвета вложенных контейнеров. */
@Composable
fun AdaptiveContainerContent(
    background: Color,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val actualBackground = background.compositeOver(containerBackgroundColor())
    val contentColor = automaticContainerContent(actualBackground, scheme.onSurface)
    val containerScheme = scheme.copy(
        onSurface = contentColor,
        onSurfaceVariant = automaticContainerContent(actualBackground, scheme.onSurfaceVariant),
        onBackground = automaticContainerContent(actualBackground, scheme.onBackground),
        outline = automaticContainerContent(actualBackground, scheme.outline)
    )
    CompositionLocalProvider(
        LocalContainerBackgroundColor provides actualBackground,
        LocalContentColor provides contentColor
    ) {
        MaterialTheme(colorScheme = containerScheme, content = content)
    }
}

/** Сохраняет выбранный оттенок содержимого, если он читаем на фактической подложке. */
@Composable
fun adaptiveContentColor(preferred: Color): Color =
    automaticContainerContent(containerBackgroundColor(), preferred)
