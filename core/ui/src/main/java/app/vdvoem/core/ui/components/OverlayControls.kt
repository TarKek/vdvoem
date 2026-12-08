package app.vdvoem.core.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerColors
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalAbsoluteTonalElevation
import androidx.compose.material3.LocalTonalElevationEnabled
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetDefaults
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties
import app.vdvoem.core.ui.theme.AdaptiveContainerContent
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.automaticContainerContent
import app.vdvoem.core.ui.theme.containerBackgroundColor

/** Диалог Material 3 с контрастом по собственной поверхности, включая вложенные кнопки. */
@Composable
fun VdvoemAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    properties: DialogProperties = DialogProperties(decorFitsSystemWindows = false)
) {
    val background = overlayBackgroundColor(containerColor, tonalElevation)
    AdaptiveContainerContent(background = background) {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            // AlertDialog is a separate window. With decor fitting disabled, this
            // keeps the dialog surface above the IME on Android 12+; imePadding
            // makes the scrollable form's viewport end at the keyboard edge.
            modifier = modifier.imePadding(),
            dismissButton = dismissButton,
            icon = icon,
            title = title,
            text = text,
            shape = shape,
            containerColor = containerColor,
            iconContentColor = automaticContainerContent(background, iconContentColor),
            titleContentColor = automaticContainerContent(background, titleContentColor),
            textContentColor = automaticContainerContent(background, textContentColor),
            tonalElevation = tonalElevation,
            properties = properties
        )
    }
}

/** Модальный лист сохраняет заливку Material 3 и задаёт свою подложку всему содержимому. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VdvoemModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentColor: Color = contentColorFor(containerColor),
    tonalElevation: Dp = 0.dp,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.windowInsets },
    properties: ModalBottomSheetProperties = ModalBottomSheetDefaults.properties,
    content: @Composable ColumnScope.() -> Unit
) {
    val background = overlayBackgroundColor(containerColor, tonalElevation)
    AdaptiveContainerContent(background = background) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            sheetState = sheetState,
            sheetMaxWidth = sheetMaxWidth,
            shape = shape,
            containerColor = containerColor,
            contentColor = automaticContainerContent(background, contentColor),
            tonalElevation = tonalElevation,
            scrimColor = scrimColor,
            dragHandle = dragHandle,
            contentWindowInsets = contentWindowInsets,
            properties = properties,
            content = content
        )
    }
}

/** Пункты меню получают стандартные MenuDefaults.itemColors уже из адаптированной темы. */
@Composable
fun VdvoemDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    scrollState: ScrollState = rememberScrollState(),
    properties: PopupProperties = PopupProperties(focusable = true),
    shape: Shape = MenuDefaults.shape,
    containerColor: Color = MenuDefaults.containerColor,
    tonalElevation: Dp = MenuDefaults.TonalElevation,
    shadowElevation: Dp = MenuDefaults.ShadowElevation,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val background = overlayBackgroundColor(containerColor, tonalElevation)
    AdaptiveContainerContent(background = background) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            offset = offset,
            scrollState = scrollState,
            properties = properties,
            shape = shape,
            containerColor = containerColor,
            tonalElevation = tonalElevation,
            shadowElevation = shadowElevation,
            border = border,
            content = content
        )
    }
}

/** Календарный диалог адаптирует также DatePicker и прозрачные кнопки внутри него. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VdvoemDatePickerDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    shape: Shape = DatePickerDefaults.shape,
    tonalElevation: Dp = DatePickerDefaults.TonalElevation,
    colors: DatePickerColors = DatePickerDefaults.colors(),
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    content: @Composable ColumnScope.() -> Unit
) {
    val background = overlayBackgroundColor(colors.containerColor, tonalElevation)
    AdaptiveContainerContent(background = background) {
        DatePickerDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            modifier = modifier,
            dismissButton = dismissButton,
            shape = shape,
            tonalElevation = tonalElevation,
            colors = colors,
            properties = properties,
            content = content
        )
    }
}

/** Повторяет расчёт Surface: тон накладывается только на surface и учитывает высоту предков. */
@Composable
internal fun overlayBackgroundColor(containerColor: Color, tonalElevation: Dp): Color {
    val scheme = MaterialTheme.colorScheme
    val elevatedContainer = if (containerColor == scheme.surface && LocalTonalElevationEnabled.current) {
        scheme.surfaceColorAtElevation(LocalAbsoluteTonalElevation.current + tonalElevation)
    } else {
        containerColor
    }
    return elevatedContainer.compositeOver(containerBackgroundColor())
}

@Preview(name = "Dialog Light")
@Preview(name = "Dialog Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun VdvoemAlertDialogPreview() {
    VdvoemTheme {
        VdvoemAlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(android.R.string.untitled)) },
            text = { Text(stringResource(android.R.string.dialog_alert_title)) },
            confirmButton = {
                VdvoemTextButton(onClick = {}) { Text(stringResource(android.R.string.ok)) }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(name = "Sheet Light")
@Preview(name = "Sheet Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun VdvoemModalBottomSheetPreview() {
    VdvoemTheme {
        VdvoemModalBottomSheet(onDismissRequest = {}) {
            Text(stringResource(android.R.string.untitled))
        }
    }
}

@Preview(name = "Menu Light")
@Preview(name = "Menu Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun VdvoemDropdownMenuPreview() {
    VdvoemTheme {
        VdvoemDropdownMenu(expanded = true, onDismissRequest = {}) {
            DropdownMenuItem(
                text = { Text(stringResource(android.R.string.untitled)) },
                onClick = {},
                colors = MenuDefaults.itemColors()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(name = "Date picker Light")
@Preview(name = "Date picker Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun VdvoemDatePickerDialogPreview() {
    VdvoemTheme {
        VdvoemDatePickerDialog(
            onDismissRequest = {},
            confirmButton = {
                VdvoemTextButton(onClick = {}) { Text(stringResource(android.R.string.ok)) }
            }
        ) {
            DatePicker(state = rememberDatePickerState())
        }
    }
}
