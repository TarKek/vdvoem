package app.vdvoem.core.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemColors
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.automaticContainerContent
import app.vdvoem.core.ui.theme.bottomNavigationContainerColor

/** Отдельный фон нижней панели без дополнительного тонального наложения. */
@Composable
fun VdvoemNavigationBar(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    NavigationBar(
        modifier = modifier,
        containerColor = bottomNavigationContainerColor(),
        tonalElevation = 0.dp,
        content = content
    )
}

/** Подписи лежат на панели, а выбранная иконка — на индикаторе. */
@Composable
fun vdvoemNavigationBarItemColors(): NavigationBarItemColors {
    val scheme = MaterialTheme.colorScheme
    val background = bottomNavigationContainerColor()
    val indicator = scheme.secondaryContainer.compositeOver(background)
    val unselected = automaticContainerContent(background, scheme.onSurfaceVariant)
    return NavigationBarItemDefaults.colors(
        selectedIconColor = automaticContainerContent(indicator, scheme.onSecondaryContainer),
        selectedTextColor = automaticContainerContent(background, scheme.onSurface),
        indicatorColor = indicator,
        unselectedIconColor = unselected,
        unselectedTextColor = unselected
    )
}

@Preview
@Preview(uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES, name = "Dark")
@Composable
private fun VdvoemNavigationBarPreview() {
    VdvoemTheme {
        VdvoemNavigationBar {
            NavigationBarItem(
                selected = true,
                onClick = {},
                icon = { Icon(Icons.Default.Home, contentDescription = null) },
                colors = vdvoemNavigationBarItemColors()
            )
        }
    }
}
