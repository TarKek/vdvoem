package app.vdvoem.core.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.appBackgroundColor
import app.vdvoem.core.ui.theme.contrastingContentColor

/** Закреплённая шапка в цвет фона; размещается в Scaffold.topBar вне прокрутки. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VdvoemTopAppBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {}
) {
    val background = appBackgroundColor()
    val contentColor = contrastingContentColor(background)
    TopAppBar(
        title = title,
        modifier = modifier,
        navigationIcon = navigationIcon,
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = background,
            scrolledContainerColor = background,
            navigationIconContentColor = contentColor,
            titleContentColor = contentColor,
            actionIconContentColor = contentColor
        ),
        scrollBehavior = null
    )
}

@Preview(name = "Light")
@Preview(name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Large font", fontScale = 2f)
@Composable
private fun VdvoemTopAppBarPreview() {
    VdvoemTheme {
        VdvoemTopAppBar(title = { Text(stringResource(android.R.string.untitled)) })
    }
}
