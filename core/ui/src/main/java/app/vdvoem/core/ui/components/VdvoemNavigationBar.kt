package app.vdvoem.core.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemColors
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.domain.settings.ColorRole
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.bottomNavigationContainerColor
import app.vdvoem.core.ui.theme.bottomNavigationShape
import app.vdvoem.core.ui.theme.contrastingContentColor

/** Отдельный фон нижней панели без дополнительного тонального наложения. */
@Composable
fun VdvoemNavigationBar(
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = NavigationBarDefaults.windowInsets,
    content: @Composable RowScope.() -> Unit
) {
    val background = bottomNavigationContainerColor()
    NavigationBar(
        modifier = modifier.clip(bottomNavigationShape()),
        containerColor = background,
        contentColor = contrastingContentColor(background),
        tonalElevation = 0.dp,
        windowInsets = windowInsets,
        content = content
    )
}

/** Подписи лежат на панели; овал выбранной иконки имеет противоположный чёрно-белый цвет. */
@Composable
fun vdvoemNavigationBarItemColors(): NavigationBarItemColors {
    val scheme = MaterialTheme.colorScheme
    val background = bottomNavigationContainerColor()
    val selectedIcon = contrastingContentColor(scheme.secondaryContainer.compositeOver(background))
    val panelContent = contrastingContentColor(background)
    return NavigationBarItemDefaults.colors(
        selectedIconColor = selectedIcon,
        selectedTextColor = panelContent,
        indicatorColor = contrastingContentColor(selectedIcon),
        unselectedIconColor = panelContent,
        unselectedTextColor = panelContent
    )
}

@Preview
@Preview(uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES, name = "Dark")
@Composable
private fun VdvoemNavigationBarPreview(
    @PreviewParameter(NavigationPanelPreviewProvider::class) panelColor: Long
) {
    val colors = mapOf(ColorRole.BOTTOM_NAVIGATION_BACKGROUND to panelColor)
    VdvoemTheme(appearance = AppearanceSettings(lightColors = colors, darkColors = colors)) {
        VdvoemNavigationBar {
            NavigationBarItem(
                selected = true,
                onClick = {},
                icon = { Icon(Icons.Default.Home, contentDescription = null) },
                label = { Text(stringResource(android.R.string.untitled)) },
                colors = vdvoemNavigationBarItemColors()
            )
            NavigationBarItem(
                selected = false,
                onClick = {},
                icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                label = { Text(stringResource(android.R.string.untitled)) },
                colors = vdvoemNavigationBarItemColors()
            )
        }
    }
}

internal class NavigationPanelPreviewProvider : PreviewParameterProvider<Long> {
    override val values = sequenceOf(
        0xFFFFFFFFL,
        0xFF000000L,
        0xFFFFFF00L,
        0xFF00FFFFL,
        0xFF000080L,
        0xFF800000L
    )
}
