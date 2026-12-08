package app.vdvoem.core.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.FloatingActionButtonElevation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.automaticContainerContent
import app.vdvoem.core.ui.theme.containerBackgroundColor
import app.vdvoem.core.ui.theme.controlStyle

private const val DisabledIconContentAlpha = 0.38f

/** Тональная иконная кнопка с общим монохромным оформлением и семантикой Material 3. */
@Composable
fun VdvoemFilledTonalIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = IconButtonDefaults.filledShape,
    colors: IconButtonColors = IconButtonDefaults.filledTonalIconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit
) {
    val style = controlStyle()
    val parent = containerBackgroundColor()
    val resolvedColors = if (style.monochrome) {
        IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = style.container,
            contentColor = style.content,
            disabledContainerColor = style.container,
            disabledContentColor = style.content.copy(alpha = DisabledIconContentAlpha)
        )
    } else {
        IconButtonColors(
            containerColor = colors.containerColor,
            contentColor = automaticContainerContent(
                colors.containerColor.compositeOver(parent),
                colors.contentColor
            ),
            disabledContainerColor = colors.disabledContainerColor,
            disabledContentColor = colors.disabledContentColor
        )
    }
    val background = (
        if (enabled) resolvedColors.containerColor else resolvedColors.disabledContainerColor
    ).compositeOver(parent)
    ControlTonalElevation {
        FilledTonalIconButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape,
            colors = resolvedColors,
            interactionSource = interactionSource
        ) {
            ControlContainerContent(background) {
                if (style.monochrome) {
                    // Обводим видимый контейнер, а не увеличенную область нажатия Material 3.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .border(VdvoemSizes.borderThin, style.content, shape),
                        contentAlignment = Alignment.Center
                    ) {
                        content()
                    }
                } else {
                    content()
                }
            }
        }
    }
}

/** Строковая подпись доступна и при скрытом анимацией текстовом узле Material 3. */
@Composable
fun VdvoemExtendedFloatingActionButton(
    text: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    shape: Shape = FloatingActionButtonDefaults.extendedFabShape,
    containerColor: Color = FloatingActionButtonDefaults.containerColor,
    contentColor: Color = contentColorFor(containerColor),
    elevation: FloatingActionButtonElevation = FloatingActionButtonDefaults.elevation(),
    interactionSource: MutableInteractionSource? = null
) {
    VdvoemExtendedFloatingActionButton(
        text = { Text(text, modifier = Modifier.clearAndSetSemantics {}) },
        icon = icon,
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = text },
        expanded = expanded,
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor,
        elevation = elevation,
        interactionSource = interactionSource
    )
}

/** Extended FAB с иконкой и подписью; параметры и анимация раскрытия — как в Material 3. */
@Composable
fun VdvoemExtendedFloatingActionButton(
    text: @Composable () -> Unit,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    shape: Shape = FloatingActionButtonDefaults.extendedFabShape,
    containerColor: Color = FloatingActionButtonDefaults.containerColor,
    contentColor: Color = contentColorFor(containerColor),
    elevation: FloatingActionButtonElevation = FloatingActionButtonDefaults.elevation(),
    interactionSource: MutableInteractionSource? = null
) {
    val style = controlStyle()
    val resolvedContainer = if (style.monochrome) style.container else containerColor
    val background = resolvedContainer.compositeOver(containerBackgroundColor())
    ControlTonalElevation {
        ExtendedFloatingActionButton(
            text = { ControlContainerContent(background, text) },
            icon = { ControlContainerContent(background, icon) },
            onClick = onClick,
            modifier = if (style.monochrome) {
                modifier.border(VdvoemSizes.borderThin, style.content, shape)
            } else {
                modifier
            },
            expanded = expanded,
            shape = shape,
            containerColor = resolvedContainer,
            contentColor = if (style.monochrome) style.content else automaticContainerContent(
                background,
                contentColor
            ),
            elevation = elevation,
            interactionSource = interactionSource
        )
    }
}

/** Extended FAB с произвольным содержимым строки, в том числе для экрана календаря. */
@Composable
fun VdvoemExtendedFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = FloatingActionButtonDefaults.extendedFabShape,
    containerColor: Color = FloatingActionButtonDefaults.containerColor,
    contentColor: Color = contentColorFor(containerColor),
    elevation: FloatingActionButtonElevation = FloatingActionButtonDefaults.elevation(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
) {
    val style = controlStyle()
    val resolvedContainer = if (style.monochrome) style.container else containerColor
    val background = resolvedContainer.compositeOver(containerBackgroundColor())
    ControlTonalElevation {
        ExtendedFloatingActionButton(
            onClick = onClick,
            modifier = if (style.monochrome) {
                modifier.border(VdvoemSizes.borderThin, style.content, shape)
            } else {
                modifier
            },
            shape = shape,
            containerColor = resolvedContainer,
            contentColor = if (style.monochrome) style.content else automaticContainerContent(
                background,
                contentColor
            ),
            elevation = elevation,
            interactionSource = interactionSource
        ) {
            val scope = this
            ControlContainerContent(background) { scope.content() }
        }
    }
}

@Preview(name = "Монохром: светлая", uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Монохром: тёмная", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MonochromeIconControlsPreview() {
    IconControlsPreview(monochrome = true)
}

@Preview(name = "Material 3: светлая", uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Material 3: тёмная", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MaterialIconControlsPreview() {
    IconControlsPreview(monochrome = false)
}

@Composable
private fun IconControlsPreview(monochrome: Boolean) {
    VdvoemTheme(appearance = AppearanceSettings(monochromeControls = monochrome)) {
        Surface {
            Column(
                modifier = Modifier.padding(VdvoemSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.lg)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                    VdvoemFilledTonalIconButton(onClick = {}) {
                        Icon(Icons.Filled.Add, contentDescription = "Добавить")
                    }
                    VdvoemFilledTonalIconButton(onClick = {}, enabled = false) {
                        Icon(Icons.Filled.Add, contentDescription = "Добавить")
                    }
                }
                VdvoemExtendedFloatingActionButton(
                    text = "Добавить",
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    onClick = {}
                )
                VdvoemExtendedFloatingActionButton(onClick = {}) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.size(VdvoemSpacing.sm))
                    Text("Добавить")
                }
            }
        }
    }
}
