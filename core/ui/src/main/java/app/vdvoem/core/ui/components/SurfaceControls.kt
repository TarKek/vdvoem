package app.vdvoem.core.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.vdvoem.core.ui.theme.AdaptiveContainerContent
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.automaticContainerContent

/** Поверхность Material 3 с собственной подложкой для текста и вложенных элементов управления. */
@Composable
fun VdvoemSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    color: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = contentColorFor(color),
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    border: BorderStroke? = null,
    content: @Composable () -> Unit
) {
    val background = overlayBackgroundColor(color, tonalElevation)
    AdaptiveContainerContent(background = background) {
        Surface(
            modifier = modifier,
            shape = shape,
            color = color,
            contentColor = automaticContainerContent(background, contentColor),
            tonalElevation = tonalElevation,
            shadowElevation = shadowElevation,
            border = border,
            content = content
        )
    }
}

/** Кликабельная перегрузка сохраняет стандартные поведение, форму и цвета Surface. */
@Composable
fun VdvoemSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RectangleShape,
    color: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = contentColorFor(color),
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    border: BorderStroke? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit
) {
    val background = overlayBackgroundColor(color, tonalElevation)
    AdaptiveContainerContent(background = background) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape,
            color = color,
            contentColor = automaticContainerContent(background, contentColor),
            tonalElevation = tonalElevation,
            shadowElevation = shadowElevation,
            border = border,
            interactionSource = interactionSource,
            content = content
        )
    }
}

@Preview(name = "Surface Light")
@Preview(name = "Surface Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun VdvoemSurfacePreview() {
    VdvoemTheme {
        VdvoemSurface(color = MaterialTheme.colorScheme.primaryContainer) {
            VdvoemTextButton(onClick = {}) { Text(stringResource(android.R.string.ok)) }
        }
    }
}

@Preview(name = "Clickable surface Light")
@Preview(name = "Clickable surface Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun VdvoemClickableSurfacePreview() {
    VdvoemTheme {
        VdvoemSurface(onClick = {}) {
            Text(stringResource(android.R.string.untitled))
        }
    }
}
