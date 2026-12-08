package app.vdvoem.core.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonColors
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.SelectableChipElevation
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.tooling.preview.Preview
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.controlStyle

/** Общие нейтральные состояния; геометрию, анимации и области нажатия задаёт Material 3. */
private object SelectionControlTokens {
    const val SubduedThumbAlpha = 0.60f
    const val SubduedContentAlpha = 0.74f
    const val SubduedContainerAlpha = 0.06f
    const val ActiveTrackAlpha = 0.60f
    const val InactiveTrackAlpha = 0.16f
    const val DisabledContentAlpha = 0.38f
    const val DisabledTrackAlpha = 0.12f
}

/** В монохромном режиме цвета темы заменяют даже явно переданные [colors]. */
@Composable
fun VdvoemSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors(),
    interactionSource: MutableInteractionSource? = null
) {
    val style = controlStyle()
    val resolvedColors = if (style.monochrome) {
        val disabledContent = style.content.copy(alpha = SelectionControlTokens.DisabledContentAlpha)
        val disabledContainer = style.container.copy(alpha = SelectionControlTokens.DisabledContentAlpha)
        SwitchDefaults.colors(
            checkedThumbColor = style.content,
            checkedTrackColor = style.container,
            checkedBorderColor = style.content,
            checkedIconColor = style.container,
            uncheckedThumbColor = style.content,
            uncheckedTrackColor = style.container,
            uncheckedBorderColor = style.content,
            uncheckedIconColor = style.container,
            disabledCheckedThumbColor = disabledContent,
            disabledCheckedTrackColor = disabledContainer,
            disabledCheckedBorderColor = disabledContent,
            disabledCheckedIconColor = disabledContainer,
            disabledUncheckedThumbColor = disabledContent,
            disabledUncheckedTrackColor = disabledContainer,
            disabledUncheckedBorderColor = disabledContent,
            disabledUncheckedIconColor = disabledContainer
        )
    } else {
        colors
    }
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        thumbContent = thumbContent,
        enabled = enabled,
        colors = resolvedColors,
        interactionSource = interactionSource
    )
}

/** Белая/чёрная заливка с контрастными галочкой и границей штатного Checkbox. */
@Composable
fun VdvoemCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: CheckboxColors = CheckboxDefaults.colors(),
    interactionSource: MutableInteractionSource? = null
) {
    val style = controlStyle()
    val resolvedColors = if (style.monochrome) {
        val disabledContent = style.content.copy(alpha = SelectionControlTokens.DisabledContentAlpha)
        val disabledContainer = style.container.copy(alpha = SelectionControlTokens.DisabledContentAlpha)
        CheckboxDefaults.colors(
            checkedColor = style.container,
            uncheckedColor = style.content,
            // У M3 один цвет галочки для enabled/disabled, поэтому выбираем его здесь.
            checkmarkColor = if (enabled) style.content else disabledContent,
            disabledCheckedColor = disabledContainer,
            disabledUncheckedColor = disabledContent,
            disabledIndeterminateColor = disabledContainer
        ).copy(
            // В 1.3.1 copy позволяет разделить checked-заливку и границу без рисования.
            checkedBorderColor = style.content,
            disabledBorderColor = disabledContent,
            disabledIndeterminateBorderColor = disabledContent
        )
    } else {
        colors
    }
    Checkbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = resolvedColors,
        interactionSource = interactionSource
    )
}

/** Кольцо и выбранная точка используют общий контрастный цвет Material 3. */
@Composable
fun VdvoemRadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: RadioButtonColors = RadioButtonDefaults.colors(),
    interactionSource: MutableInteractionSource? = null
) {
    val style = controlStyle()
    val resolvedColors = if (style.monochrome) {
        val disabledContent = style.content.copy(alpha = SelectionControlTokens.DisabledContentAlpha)
        RadioButtonDefaults.colors(
            selectedColor = style.content,
            unselectedColor = style.content,
            disabledSelectedColor = disabledContent,
            disabledUnselectedColor = disabledContent
        )
    } else {
        colors
    }
    RadioButton(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = resolvedColors,
        interactionSource = interactionSource
    )
}

/** Стандартный value-based Slider 1.3.1 с нейтральной дорожкой и контрастным бегунком. */
@Composable
fun VdvoemSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors = SliderDefaults.colors(),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() }
) {
    val style = controlStyle()
    val resolvedColors = if (style.monochrome) {
        val activeTrack = style.content
            .copy(alpha = SelectionControlTokens.ActiveTrackAlpha)
            .compositeOver(style.container)
        val inactiveTrack = style.content
            .copy(alpha = SelectionControlTokens.InactiveTrackAlpha)
            .compositeOver(style.container)
        val disabledContent = style.content.copy(alpha = SelectionControlTokens.DisabledContentAlpha)
        val disabledTrack = style.content.copy(alpha = SelectionControlTokens.DisabledTrackAlpha)
        SliderDefaults.colors(
            thumbColor = style.content,
            activeTrackColor = activeTrack,
            activeTickColor = style.container,
            inactiveTrackColor = inactiveTrack,
            inactiveTickColor = activeTrack,
            disabledThumbColor = disabledContent,
            disabledActiveTrackColor = disabledTrack,
            disabledActiveTickColor = style.container.copy(alpha = SelectionControlTokens.DisabledContentAlpha),
            disabledInactiveTrackColor = disabledTrack,
            disabledInactiveTickColor = disabledContent
        )
    } else {
        colors
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        colors = resolvedColors,
        interactionSource = interactionSource
    )
}

/**
 * В монохромном режиме заменяет [colors] и [border], включая явно переданные.
 * Чипы выбора самой палитры должны использовать Material FilterChip напрямую.
 */
@Composable
fun VdvoemFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    shape: Shape = FilterChipDefaults.shape,
    colors: SelectableChipColors = FilterChipDefaults.filterChipColors(),
    elevation: SelectableChipElevation? = FilterChipDefaults.filterChipElevation(),
    border: BorderStroke? = FilterChipDefaults.filterChipBorder(enabled, selected),
    interactionSource: MutableInteractionSource? = null
) {
    val style = controlStyle()
    val resolvedColors = if (style.monochrome) {
        val subduedContainer = style.content
            .copy(alpha = SelectionControlTokens.SubduedContainerAlpha)
            .compositeOver(style.container)
        val subduedContent = style.content.copy(alpha = SelectionControlTokens.SubduedContentAlpha)
        val disabledContent = style.content.copy(alpha = SelectionControlTokens.DisabledContentAlpha)
        FilterChipDefaults.filterChipColors(
            containerColor = subduedContainer,
            labelColor = subduedContent,
            iconColor = subduedContent,
            disabledContainerColor = subduedContainer.copy(alpha = SelectionControlTokens.DisabledContentAlpha),
            disabledLabelColor = disabledContent,
            disabledLeadingIconColor = disabledContent,
            disabledTrailingIconColor = disabledContent,
            selectedContainerColor = style.container,
            disabledSelectedContainerColor = style.container.copy(alpha = SelectionControlTokens.DisabledContentAlpha),
            selectedLabelColor = style.content,
            selectedLeadingIconColor = style.content,
            selectedTrailingIconColor = style.content
        )
    } else {
        colors
    }
    val resolvedBorder = if (style.monochrome) {
        FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = style.content.copy(alpha = SelectionControlTokens.SubduedThumbAlpha),
            selectedBorderColor = style.content,
            disabledBorderColor = style.content.copy(alpha = SelectionControlTokens.DisabledContentAlpha),
            disabledSelectedBorderColor = style.content.copy(alpha = SelectionControlTokens.DisabledContentAlpha),
            borderWidth = VdvoemSizes.borderThin,
            selectedBorderWidth = VdvoemSizes.borderThin
        )
    } else {
        border
    }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier,
        enabled = enabled,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        shape = shape,
        colors = resolvedColors,
        elevation = elevation,
        border = resolvedBorder,
        interactionSource = interactionSource
    )
}

@Preview(name = "Выбор — светлая", showBackground = true)
@Preview(
    name = "Выбор — тёмная",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun SelectionControlsPreview() {
    VdvoemTheme {
        Surface {
            Column(
                modifier = Modifier.padding(VdvoemSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
            ) {
                listOf(true, false).forEach { enabled ->
                    Text(if (enabled) "Доступно" else "Недоступно")
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VdvoemSwitch(checked = true, onCheckedChange = {}, enabled = enabled)
                        VdvoemSwitch(checked = false, onCheckedChange = {}, enabled = enabled)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        VdvoemCheckbox(checked = true, onCheckedChange = {}, enabled = enabled)
                        VdvoemCheckbox(checked = false, onCheckedChange = {}, enabled = enabled)
                        VdvoemRadioButton(selected = true, onClick = {}, enabled = enabled)
                        VdvoemRadioButton(selected = false, onClick = {}, enabled = enabled)
                    }
                    VdvoemSlider(
                        value = 0.5f,
                        onValueChange = {},
                        modifier = Modifier.fillMaxWidth(),
                        enabled = enabled,
                        steps = 3
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                        VdvoemFilterChip(
                            selected = true,
                            onClick = {},
                            label = { Text("Пример") },
                            enabled = enabled,
                            leadingIcon = { Icon(Icons.Default.Check, contentDescription = null) }
                        )
                        VdvoemFilterChip(
                            selected = false,
                            onClick = {},
                            label = { Text("Пример") },
                            enabled = enabled
                        )
                    }
                }
            }
        }
    }
}
