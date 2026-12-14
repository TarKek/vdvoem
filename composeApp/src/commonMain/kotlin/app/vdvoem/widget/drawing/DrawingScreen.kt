@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.vdvoem.widget.drawing

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
import androidx.lifecycle.viewmodel.compose.viewModel
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.ui.components.*
import app.vdvoem.core.ui.theme.*
import app.vdvoem.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview
import org.koin.compose.koinInject

@Composable
fun DrawingScreen(modifier: Modifier = Modifier) {
    val repository = koinInject<PairEntryRepository>()
    val model = viewModel<DrawingModel> { DrawingModel(repository) }
    EditorContent(model.state, modifier, model::edit, model::undo, model::redo, model::saveDraft,
        model::send, model::hide, model::observe)
}

@Composable
private fun EditorContent(
    state: Editor, modifier: Modifier, edit: (Drawing) -> Unit, undo: () -> Unit, redo: () -> Unit,
    retry: () -> Unit, send: () -> Unit, hide: () -> Unit, reload: () -> Unit
) {
    val image = state.drawing
    var ink by rememberSaveable { mutableIntStateOf(1) }
    var erase by rememberSaveable { mutableStateOf(false) }
    val tool = if (erase && image.hasInk) ERASER else ink
    var width by rememberSaveable { mutableIntStateOf(1) }
    var clear by rememberSaveable { mutableStateOf(false) }
    var preview by remember(state.access) { mutableStateOf(false) }
    val gap = VdvoemSpacing
    val sizes = VdvoemSizes
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val canvasMax = minOf(sizes.sheetMax, maxHeight * .8f)
        Column(Modifier.widthIn(max = sizes.sheetMax).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = gap.screenHorizontal).padding(top = gap.md, bottom = gap.listBottom),
            verticalArrangement = Arrangement.spacedBy(gap.sm)) {
            if (state.loadFailed) {
                Text(stringResource(Res.string.drw_load_error))
                VdvoemButton(reload) { Text(stringResource(Res.string.drw_retry)) }
                return@Column
            }
            if (state.access == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                return@Column
            }
            SectionHeader(stringResource(Res.string.drw_title), trailing = {
                Row {
                    IconButton(undo, enabled = state.undo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, stringResource(Res.string.drw_undo))
                    }
                    IconButton(redo, enabled = state.redo) {
                        Icon(Icons.AutoMirrored.Filled.Redo, stringResource(Res.string.drw_redo))
                    }
                    IconButton({ clear = true }, enabled = image.hasInk) {
                        Icon(Icons.Default.DeleteOutline, stringResource(Res.string.drw_clear))
                    }
                }
            })
            Box(Modifier.widthIn(max = canvasMax).align(Alignment.CenterHorizontally)) {
                DrawingCanvas(image, stringResource(Res.string.drw_canvas), tool, width, edit)
            }
            if (image.full) Text(stringResource(Res.string.drw_limit))
            Swatches(paints, listOf(Res.string.drw_navy, Res.string.drw_red, Res.string.drw_orange,
                Res.string.drw_yellow, Res.string.drw_green, Res.string.drw_blue, Res.string.drw_purple,
                Res.string.drw_white), tool) { ink = it; erase = false }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(gap.sm)) {
                listOf(Res.string.drw_thin, Res.string.drw_medium, Res.string.drw_thick).forEachIndexed { i, label ->
                    VdvoemFilterChip(width == i, { width = i }, { Text(stringResource(label)) },
                        Modifier.heightIn(min = sizes.minimumTouchTarget))
                }
                VdvoemFilterChip(tool == ERASER, { erase = !erase },
                    { Text(stringResource(Res.string.drw_eraser)) }, Modifier.heightIn(min = sizes.minimumTouchTarget),
                    enabled = image.hasInk)
            }
            Text(stringResource(Res.string.drw_background), style = MaterialTheme.typography.labelLarge)
            Swatches(papers, listOf(Res.string.drw_cream, Res.string.drw_rose, Res.string.drw_mint,
                Res.string.drw_night), image.paper) { edit(image.copy(paper = it)) }
            Text(stringResource(when {
                state.draftFailed -> Res.string.drw_draft_error
                state.saving -> Res.string.drw_saving
                image.hasInk -> Res.string.drw_saved
                else -> Res.string.drw_hint
            }), style = MaterialTheme.typography.bodyMedium)
            if (state.draftFailed) VdvoemTextButton(retry) { Text(stringResource(Res.string.drw_retry)) }
            if (!state.connected) Text(stringResource(Res.string.drw_connect))
            VdvoemButton({ preview = true }, Modifier.fillMaxWidth(), enabled = image.hasInk && !state.busy) {
                Text(stringResource(Res.string.drw_preview))
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.result != null && state.result != Result.HideFailed) {
                Text(stringResource(if (state.result == Result.Queued) Res.string.drw_queued else Res.string.drw_send_error),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (state.connected) {
                SectionHeader(stringResource(Res.string.drw_inbox))
                if (state.incoming != null) {
                    Box(Modifier.widthIn(max = canvasMax).align(Alignment.CenterHorizontally)) {
                        DrawingCanvas(state.incoming, stringResource(Res.string.drw_received))
                    }
                    if (state.hidden) Text(stringResource(Res.string.drw_hidden))
                    else VdvoemTextButton(hide, enabled = !state.busy) { Text(stringResource(Res.string.drw_hide)) }
                    if (state.result == Result.HideFailed) Text(stringResource(Res.string.drw_hide_error))
                } else Text(stringResource(if (state.invalid) Res.string.drw_invalid else Res.string.drw_wait))
            }
        }
    }
    if (clear) VdvoemAlertDialog(
        onDismissRequest = { clear = false },
        title = { Text(stringResource(Res.string.drw_clear_title)) },
        confirmButton = { VdvoemTextButton({ clear = false; erase = false; edit(Drawing(image.paper)) }) { Text(stringResource(Res.string.drw_clear)) } },
        dismissButton = { VdvoemTextButton({ clear = false }) { Text(stringResource(Res.string.drw_cancel)) } }
    )
    if (preview) VdvoemAlertDialog(
        onDismissRequest = { preview = false },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(gap.md)) {
                DrawingCanvas(image, stringResource(Res.string.drw_preview))
                Text(stringResource(if (state.connected) Res.string.drw_sync else Res.string.drw_connect))
            }
        },
        confirmButton = {
            if (state.connected) VdvoemButton({ preview = false; send() }) { Text(stringResource(Res.string.drw_send)) }
        },
        dismissButton = { VdvoemTextButton({ preview = false }) { Text(stringResource(Res.string.drw_back)) } }
    )
}

@Composable
private fun Swatches(colors: IntArray, names: List<StringResource>, selected: Int, choose: (Int) -> Unit) {
    FlowRow(Modifier.selectableGroup()) {
        colors.forEachIndexed { i, value ->
            val color = Color(value)
            val label = stringResource(names[i])
            Box(Modifier.size(VdvoemSizes.minimumTouchTarget)
                .selectable(selected == i, role = Role.RadioButton, onClick = { choose(i) })
                .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(VdvoemSizes.avatarSm).background(color, CircleShape)
                    .border(VdvoemSizes.borderThin, MaterialTheme.colorScheme.outline, CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (selected == i) Icon(Icons.Default.Check, null,
                        tint = Color(if (color.luminance() > .179f) paints.first() else paints.last()))
                }
            }
        }
    }
}

@Preview
@Composable
private fun DrawingPreview() {
    VdvoemTheme {
        EditorContent(Editor(PreferenceAccess("me", "pair", true)), Modifier, {}, {}, {}, {}, {}, {}, {})
    }
}
