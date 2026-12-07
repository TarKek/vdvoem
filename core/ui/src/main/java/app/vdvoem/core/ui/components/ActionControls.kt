package app.vdvoem.core.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalTonalElevationEnabled
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SingleChoiceSegmentedButtonRowScope
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.ui.theme.ControlStyle
import app.vdvoem.core.ui.theme.LocalContainerBackgroundColor
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.automaticContainerContent
import app.vdvoem.core.ui.theme.containerBackgroundColor
import app.vdvoem.core.ui.theme.controlStyle

private object ActionControlTokens {
    const val DisabledContentAlpha = 0.38f
    const val InactiveSegmentContainerAlpha = 0.16f
    const val InactiveSegmentContentAlpha = 0.74f
    const val InactiveSegmentBorderAlpha = 0.60f
    const val DisabledInactiveSegmentContainerAlpha = 0.08f
}

/** Кнопка Material 3; монохромная заливка различима благодаря контрастной обводке. */
@Composable
fun VdvoemButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.medium,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
) {
    val style = controlStyle()
    val parent = containerBackgroundColor()
    val resolvedColors = if (style.monochrome) {
        style.actionButtonColors()
    } else {
        colors.readableActionColors(colors.containerColor.compositeOver(parent))
    }
    val background = resolvedColors.actionBackground(enabled, parent)
    ControlTonalElevation {
        Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape,
            colors = resolvedColors,
            elevation = elevation,
            border = when {
                style.monochrome -> style.actionBorder(enabled, border?.width ?: VdvoemSizes.borderThin)
                enabled -> border?.readableActionBorder(background)
                else -> border
            },
            contentPadding = contentPadding,
            interactionSource = interactionSource
        ) {
            val scope = this
            ControlContainerContent(background) { scope.content() }
        }
    }
}

/** Тональная кнопка с тем же контрактом и состояниями, что у Material 3. */
@Composable
fun VdvoemFilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.medium,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    elevation: ButtonElevation? = ButtonDefaults.filledTonalButtonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
) {
    val style = controlStyle()
    val parent = containerBackgroundColor()
    val resolvedColors = if (style.monochrome) {
        style.actionButtonColors()
    } else {
        colors.readableActionColors(colors.containerColor.compositeOver(parent))
    }
    val background = resolvedColors.actionBackground(enabled, parent)
    ControlTonalElevation {
        FilledTonalButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape,
            colors = resolvedColors,
            elevation = elevation,
            border = when {
                style.monochrome -> style.actionBorder(enabled, border?.width ?: VdvoemSizes.borderThin)
                enabled -> border?.readableActionBorder(background)
                else -> border
            },
            contentPadding = contentPadding,
            interactionSource = interactionSource
        ) {
            val scope = this
            ControlContainerContent(background) { scope.content() }
        }
    }
}

/** В монохромном режиме контурная кнопка также получает нейтральное непрозрачное тело. */
@Composable
fun VdvoemOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.medium,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
) {
    val style = controlStyle()
    val parent = containerBackgroundColor()
    val resolvedColors = if (style.monochrome) {
        style.actionButtonColors()
    } else {
        colors.readableActionColors(colors.containerColor.compositeOver(parent))
    }
    val background = resolvedColors.actionBackground(enabled, parent)
    ControlTonalElevation {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape,
            colors = resolvedColors,
            elevation = elevation,
            border = when {
                style.monochrome -> style.actionBorder(enabled, border?.width ?: VdvoemSizes.borderThin)
                enabled -> border?.readableActionBorder(background)
                else -> border
            },
            contentPadding = contentPadding,
            interactionSource = interactionSource
        ) {
            val scope = this
            ControlContainerContent(background) { scope.content() }
        }
    }
}

/** Второстепенное действие без заливки; контраст считается по фактической подложке. */
@Composable
fun VdvoemTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.medium,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
) {
    val style = controlStyle()
    val parent = containerBackgroundColor()
    val resolvedColors = if (style.monochrome) {
        val contentColor = automaticContainerContent(parent, style.content)
        ButtonColors(
            containerColor = Color.Transparent,
            contentColor = contentColor,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = contentColor.copy(alpha = ActionControlTokens.DisabledContentAlpha)
        )
    } else {
        colors.readableActionColors(colors.containerColor.compositeOver(parent))
    }
    val background = resolvedColors.actionBackground(enabled, parent)
    ControlTonalElevation {
        TextButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape,
            colors = resolvedColors,
            elevation = elevation,
            border = when {
                style.monochrome && border != null -> style.actionBorder(enabled, border.width)
                !style.monochrome && enabled -> border?.readableActionBorder(background)
                else -> border
            },
            contentPadding = contentPadding,
            interactionSource = interactionSource
        ) {
            val scope = this
            ControlContainerContent(background) { scope.content() }
        }
    }
}

/** Выбор различим по заливке и обводке даже при переданном пустом [icon]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SingleChoiceSegmentedButtonRowScope.VdvoemSegmentedButton(
    selected: Boolean,
    onClick: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: SegmentedButtonColors = SegmentedButtonDefaults.colors(),
    border: BorderStroke = SegmentedButtonDefaults.borderStroke(
        colors.actionSegmentBorderColor(enabled, selected)
    ),
    interactionSource: MutableInteractionSource? = null,
    icon: @Composable () -> Unit = { SegmentedButtonDefaults.Icon(selected) },
    label: @Composable () -> Unit
) {
    val style = controlStyle()
    val parent = containerBackgroundColor()
    val resolvedColors = if (style.monochrome) {
        style.actionSegmentColors()
    } else {
        colors.readableActionSegmentColors(parent)
    }
    val background = when {
        enabled && selected -> resolvedColors.activeContainerColor
        enabled -> resolvedColors.inactiveContainerColor
        selected -> resolvedColors.disabledActiveContainerColor
        else -> resolvedColors.disabledInactiveContainerColor
    }.compositeOver(parent)
    ControlTonalElevation {
        SegmentedButton(
            selected = selected,
            onClick = onClick,
            shape = shape,
            modifier = modifier,
            enabled = enabled,
            colors = resolvedColors,
            border = when {
                style.monochrome -> BorderStroke(
                    border.width,
                    resolvedColors.actionSegmentBorderColor(enabled, selected)
                )
                enabled -> border.readableActionBorder(background)
                else -> border
            },
            interactionSource = interactionSource,
            icon = { ControlContainerContent(background, icon) },
            label = { ControlContainerContent(background, label) }
        )
    }
}

/** Передаёт только подложку: цвет содержимого и disabled-состояния задаёт сам контрол. */
@Composable
internal fun ControlContainerContent(background: Color, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContainerBackgroundColor provides background, content = content)
}

/** Пользовательская заливка остаётся точной и внутри приподнятой Surface. */
@Composable
internal fun ControlTonalElevation(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalTonalElevationEnabled provides false, content = content)
}

private fun ButtonColors.actionBackground(enabled: Boolean, parent: Color): Color =
    (if (enabled) containerColor else disabledContainerColor).compositeOver(parent)

private fun ButtonColors.readableActionColors(background: Color): ButtonColors = ButtonColors(
    containerColor = containerColor,
    contentColor = automaticContainerContent(background, contentColor),
    disabledContainerColor = disabledContainerColor,
    disabledContentColor = disabledContentColor
)

private fun BorderStroke.readableActionBorder(background: Color): BorderStroke {
    val preferred = (brush as? SolidColor)?.value ?: return this
    return BorderStroke(width, automaticContainerContent(background, preferred))
}

private fun ControlStyle.actionButtonColors(): ButtonColors {
    return ButtonColors(
        containerColor = container,
        contentColor = content,
        disabledContainerColor = container,
        disabledContentColor = content.copy(alpha = ActionControlTokens.DisabledContentAlpha)
    )
}

private fun ControlStyle.actionBorder(enabled: Boolean, width: Dp): BorderStroke = BorderStroke(
    width = width,
    color = if (enabled) content else content.copy(alpha = ActionControlTokens.DisabledContentAlpha)
)

@OptIn(ExperimentalMaterial3Api::class)
private fun ControlStyle.actionSegmentColors(): SegmentedButtonColors {
    val disabledContent = content.copy(alpha = ActionControlTokens.DisabledContentAlpha)
    return SegmentedButtonColors(
        activeContainerColor = container,
        activeContentColor = content,
        activeBorderColor = content,
        inactiveContainerColor = content
            .copy(alpha = ActionControlTokens.InactiveSegmentContainerAlpha)
            .compositeOver(container),
        inactiveContentColor = content.copy(alpha = ActionControlTokens.InactiveSegmentContentAlpha),
        inactiveBorderColor = content.copy(alpha = ActionControlTokens.InactiveSegmentBorderAlpha),
        disabledActiveContainerColor = container,
        disabledActiveContentColor = disabledContent,
        disabledActiveBorderColor = disabledContent,
        disabledInactiveContainerColor = content
            .copy(alpha = ActionControlTokens.DisabledInactiveSegmentContainerAlpha)
            .compositeOver(container),
        disabledInactiveContentColor = disabledContent,
        disabledInactiveBorderColor = disabledContent
    )
}

@OptIn(ExperimentalMaterial3Api::class)
private fun SegmentedButtonColors.readableActionSegmentColors(parent: Color): SegmentedButtonColors {
    val activeBackground = activeContainerColor.compositeOver(parent)
    val inactiveBackground = inactiveContainerColor.compositeOver(parent)
    return SegmentedButtonColors(
        activeContainerColor = activeContainerColor,
        activeContentColor = automaticContainerContent(activeBackground, activeContentColor),
        activeBorderColor = automaticContainerContent(activeBackground, activeBorderColor),
        inactiveContainerColor = inactiveContainerColor,
        inactiveContentColor = automaticContainerContent(inactiveBackground, inactiveContentColor),
        inactiveBorderColor = automaticContainerContent(inactiveBackground, inactiveBorderColor),
        disabledActiveContainerColor = disabledActiveContainerColor,
        disabledActiveContentColor = disabledActiveContentColor,
        disabledActiveBorderColor = disabledActiveBorderColor,
        disabledInactiveContainerColor = disabledInactiveContainerColor,
        disabledInactiveContentColor = disabledInactiveContentColor,
        disabledInactiveBorderColor = disabledInactiveBorderColor
    )
}

@OptIn(ExperimentalMaterial3Api::class)
private fun SegmentedButtonColors.actionSegmentBorderColor(enabled: Boolean, selected: Boolean): Color =
    when {
        enabled && selected -> activeBorderColor
        enabled -> inactiveBorderColor
        selected -> disabledActiveBorderColor
        else -> disabledInactiveBorderColor
    }

@Preview(name = "Монохромные · светлая", widthDp = 400, showBackground = true)
@Preview(
    name = "Монохромные · тёмная",
    widthDp = 400,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun MonochromeActionControlsPreview() {
    VdvoemTheme {
        ActionControlsPreviewContent()
    }
}

@Preview(name = "Material · светлая", widthDp = 400, showBackground = true)
@Preview(
    name = "Material · тёмная",
    widthDp = 400,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun MaterialActionControlsPreview() {
    VdvoemTheme(appearance = AppearanceSettings(monochromeControls = false)) {
        ActionControlsPreviewContent()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionControlsPreviewContent() {
    Surface {
        Column(
            modifier = Modifier.padding(VdvoemSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                VdvoemButton(onClick = {}) { Text("Сохранить") }
                VdvoemButton(onClick = {}, enabled = false) { Text("Сохранить") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                VdvoemFilledTonalButton(onClick = {}) { Text("Добавить") }
                VdvoemFilledTonalButton(onClick = {}, enabled = false) { Text("Добавить") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                VdvoemOutlinedButton(onClick = {}) { Text("Изменить") }
                VdvoemOutlinedButton(onClick = {}, enabled = false) { Text("Изменить") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                VdvoemTextButton(onClick = {}) { Text("Отмена") }
                VdvoemTextButton(onClick = {}, enabled = false) { Text("Отмена") }
            }
            // Как в экранах вкладок: различие выбора видно и без значка.
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                VdvoemSegmentedButton(
                    selected = true,
                    onClick = {},
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = {}
                ) { Text("Выбрано") }
                VdvoemSegmentedButton(
                    selected = false,
                    onClick = {},
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = {}
                ) { Text("Не выбрано") }
            }
            // Стандартная галочка и семантика выбранного состояния также сохранены.
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                VdvoemSegmentedButton(
                    selected = true,
                    onClick = {},
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    enabled = false
                ) { Text("Выбрано") }
                VdvoemSegmentedButton(
                    selected = false,
                    onClick = {},
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    enabled = false
                ) { Text("Не выбрано") }
            }
        }
    }
}
