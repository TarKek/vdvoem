package app.vdvoem.core.ui.components

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import app.vdvoem.core.ui.components.VdvoemButton as Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTonalElevationEnabled
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import org.jetbrains.compose.ui.tooling.preview.Preview
import app.vdvoem.core.ui.theme.AdaptiveContainerContent
import app.vdvoem.core.ui.theme.VdvoemElevation
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.appBackgroundColor
import app.vdvoem.core.ui.theme.automaticContainerContent
import app.vdvoem.core.ui.theme.containerBackgroundColor
import app.vdvoem.core.ui.theme.modernDesignEnabled
import app.vdvoem.core.domain.settings.AppearanceSettings

/** Заголовок секции с опциональным действием справа. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
    ) {
        Text(
            text = title,
            color = automaticContainerContent(containerBackgroundColor(), MaterialTheme.colorScheme.onBackground),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.CenterVertically).semantics { heading() }
        )
        trailing?.invoke()
    }
}

/** Базовая карточка бренда с обычной заливкой и общими отступами. */
@Composable
fun VdvoemCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val actualBackground = containerColor.compositeOver(containerBackgroundColor())
    val modern = modernDesignEnabled()
    val padding = if (modern) VdvoemSpacing.lg else VdvoemSpacing.xl
    CompositionLocalProvider(LocalTonalElevationEnabled provides false) {
        val cardContent: @Composable ColumnScope.() -> Unit = {
            AdaptiveContainerContent(background = actualBackground) {
                Column(modifier = Modifier.padding(padding), content = content)
            }
        }
        val colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = automaticContainerContent(actualBackground, MaterialTheme.colorScheme.onSurface)
        )
        val elevation = CardDefaults.cardElevation(defaultElevation = VdvoemElevation.card)
        if (onClick != null) {
            Card(
                onClick = onClick,
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = colors,
                elevation = elevation,
                content = cardContent
            )
        } else {
            Card(
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = colors,
                elevation = elevation,
                content = cardContent
            )
        }
    }
}

/** Пустое состояние с компактным акцентом, пояснением и опциональным действием. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val background = containerBackgroundColor()
    val scheme = MaterialTheme.colorScheme
    val iconBackground = scheme.primaryContainer.compositeOver(background)
    val modern = modernDesignEnabled()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                vertical = if (modern) VdvoemSpacing.xxl else VdvoemSpacing.xxxl,
                horizontal = if (modern) VdvoemSpacing.lg else VdvoemSpacing.xxl
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = if (modern) MaterialTheme.shapes.large else CircleShape,
            color = scheme.primaryContainer,
            modifier = Modifier.size(if (modern) VdvoemSizes.touchTarget + VdvoemSpacing.sm else VdvoemSpacing.huge + VdvoemSpacing.xxl)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = automaticContainerContent(iconBackground, scheme.onPrimaryContainer),
                modifier = Modifier.padding(VdvoemSpacing.lg)
            )
        }
        Spacer(modifier = Modifier.height(VdvoemSpacing.lg))
        Text(
            text = title,
            color = automaticContainerContent(background, scheme.onSurface),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = automaticContainerContent(background, scheme.onSurfaceVariant),
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(VdvoemSpacing.xl))
            Button(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

/** Маленький «бейдж» с текстом и необязательной иконкой. */
@Composable
fun InfoPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val scheme = MaterialTheme.colorScheme
    val background = scheme.secondaryContainer
    val actualBackground = background.compositeOver(containerBackgroundColor())
    val contentColor = automaticContainerContent(actualBackground, scheme.onSecondaryContainer)
    AdaptiveContainerContent(background = actualBackground) {
        Surface(
            modifier = modifier,
            shape = MaterialTheme.shapes.small,
            color = background,
            contentColor = contentColor
        ) {
            Row(
                modifier = Modifier.padding(horizontal = VdvoemSpacing.md, vertical = VdvoemSpacing.xs + VdvoemSpacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs + VdvoemSpacing.xxs)
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(VdvoemSizes.iconSm)
                    )
                }
                Text(text = text, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Preview(name = "Info pill")
@Composable
private fun InfoPillPreview() {
    VdvoemTheme {
        Surface(color = appBackgroundColor()) {
            InfoPill(text = "Через 12 дней", icon = Icons.Filled.Favorite)
        }
    }
}

@Preview(name = "Классический")
@Composable
private fun ClassicCardPreview() {
    VdvoemTheme(appearance = AppearanceSettings(modernDesign = false)) {
        Surface(color = appBackgroundColor()) {
            VdvoemCard {
                Text("Вы вдвоём", style = MaterialTheme.typography.titleLarge)
                InfoPill(text = "Через 12 дней")
            }
        }
    }
}

@Preview(name = "Заголовок")
@Composable
private fun SectionHeaderPreview() {
    VdvoemTheme {
        Surface(color = appBackgroundColor()) {
            SectionHeader(
                title = "Ближайшие события",
                modifier = Modifier.padding(VdvoemSpacing.xl),
                trailing = { InfoPill(text = "На этой неделе") }
            )
        }
    }
}

@Preview(name = "Card")
@Composable
private fun VdvoemCardPreview() {
    VdvoemTheme {
        Surface(color = appBackgroundColor()) {
            VdvoemCard(modifier = Modifier.padding(VdvoemSpacing.xl)) {
                SectionHeader(title = "Ближайшее")
                Text(text = "До годовщины осталось 12 дней", color = MaterialTheme.colorScheme.onSurfaceVariant)
                InfoPill(text = "Годовщина", icon = Icons.Filled.Favorite)
            }
        }
    }
}

@Preview(name = "Пусто")
@Composable
private fun EmptyStatePreview() {
    VdvoemTheme {
        Surface(color = appBackgroundColor()) {
            EmptyState(
                icon = Icons.Filled.Favorite,
                title = "Пока пусто",
                message = "Добавьте первое событие, чтобы начать отсчёт",
                actionLabel = "Добавить",
                onAction = {}
            )
        }
    }
}
