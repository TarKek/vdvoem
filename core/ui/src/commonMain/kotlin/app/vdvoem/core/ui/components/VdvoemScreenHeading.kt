package app.vdvoem.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import org.jetbrains.compose.ui.tooling.preview.Preview
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.appBackgroundColor
import app.vdvoem.core.ui.theme.automaticContainerContent
import app.vdvoem.core.ui.theme.modernDesignEnabled

/** Обычный заголовок экрана: размещается первым элементом прокручиваемого содержимого. */
@Composable
fun VdvoemScreenHeading(
    title: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null
) {
    val contentColor = automaticContainerContent(
        appBackgroundColor(),
        MaterialTheme.colorScheme.onBackground
    )
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = VdvoemSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            leading?.invoke()
            Text(
                text = title,
                style = if (modernDesignEnabled()) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineLarge,
                color = contentColor,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
        }
    }
}

@Preview(name = "Light")
@Composable
private fun VdvoemScreenHeadingPreview() {
    VdvoemTheme {
        VdvoemScreenHeading(title = "Заголовок экрана")
    }
}
