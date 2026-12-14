@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.vdvoem.feature.bingo

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.ui.components.*
import app.vdvoem.core.ui.theme.*
import app.vdvoem.feature.bingo.resources.*
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@Composable
internal fun BingoScreen(
    state: BingoState,
    create: (PreferenceAccess, BingoSeed) -> Unit,
    update: (PreferenceAccess, Board, BingoCell) -> Unit,
    retry: () -> Unit,
    clearError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val access = state.access
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = VdvoemSpacing.screenHorizontal).padding(bottom = VdvoemSpacing.listBottom),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)) {
        when {
            state.failed -> EmptyState(Icons.Filled.GridOn, stringResource(Res.string.bingo_load_error),
                stringResource(Res.string.bingo_retry_hint), actionLabel = stringResource(Res.string.bingo_retry), onAction = retry)
            access == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            !access.connected || access.pairId.isBlank() -> EmptyState(Icons.Filled.GridOn,
                stringResource(Res.string.bingo_pair), stringResource(Res.string.bingo_pair_hint))
            else -> key(access.pairId, state.current) {
                var month by rememberSaveable { mutableStateOf(state.current) }
                val board = state.boards[month]
                val history = state.boards.keys.filter { it < state.current }.sortedDescending()
                var showHistory by rememberSaveable { mutableStateOf(false) }
                if (month < state.current && board == null) LaunchedEffect(month) { month = state.current }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                    listOf(state.current, state.next).forEach { target ->
                        VdvoemFilterChip(month == target, { month = target; clearError() }, { Text(monthLabel(target)) },
                            enabled = !state.saving)
                    }
                    if (history.isNotEmpty()) VdvoemTextButton(onClick = { showHistory = true }, enabled = !state.saving) {
                        Text(stringResource(Res.string.bingo_history))
                    }
                }
                if (showHistory) VdvoemAlertDialog(
                    onDismissRequest = { showHistory = false },
                    title = { Text(stringResource(Res.string.bingo_history)) },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            history.forEach { past ->
                                val previous = state.boards.getValue(past)
                                VdvoemTextButton(onClick = { month = past; showHistory = false; clearError() }) {
                                    Text(stringResource(Res.string.bingo_summary, monthLabel(past), previous.count, previous.cells.size))
                                }
                            }
                        }
                    },
                    confirmButton = { VdvoemTextButton({ showHistory = false }) { Text(stringResource(Res.string.bingo_close)) } }
                )
                val home = stringArrayResource(Res.array.bingo_home)
                val outside = stringArrayResource(Res.array.bingo_outside)
                if (state.writeFailed) WriteError()
                if (state.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                key(month, board?.id) {
                    if (board != null) {
                        if (month < state.current) SectionHeader(monthLabel(month))
                        Play(board, state, home + outside, clearError) { update(access, board, it) }
                    } else if (month >= state.current) {
                        Setup(month, home, outside, state.saving) { create(access, it) }
                    }
                }
                Text(stringResource(Res.string.bingo_offline), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun monthLabel(month: String): String = stringResource(Res.string.bingo_month,
    stringArrayResource(Res.array.bingo_months)[month.takeLast(2).toInt() - 1], month.take(4))

@Composable
private fun Setup(month: String, home: List<String>, outside: List<String>, saving: Boolean, create: (BingoSeed) -> Unit) {
    var size by rememberSaveable { mutableIntStateOf(3) }
    var pack by rememberSaveable { mutableIntStateOf(0) }
    var draft by rememberSaveable { mutableStateOf("") }
    val custom = draft.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val error = when {
        custom.size > size * size -> Res.string.bingo_too_many
        custom.any { !validTask(it) } -> Res.string.bingo_long
        custom.distinctBy { it.lowercase() }.size < custom.size -> Res.string.bingo_duplicate
        else -> null
    }
    VdvoemCard {
        SectionHeader(stringResource(Res.string.bingo_empty))
        Text(stringResource(Res.string.bingo_rules), Modifier.padding(vertical = VdvoemSpacing.sm))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            for (n in 3..5) VdvoemFilterChip(n == size, { size = n },
                { Text(stringResource(Res.string.bingo_size, n, n)) }, enabled = !saving)
        }
        SectionHeader(stringResource(Res.string.bingo_pack))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            stringArrayResource(Res.array.bingo_packs).forEachIndexed { index, name ->
                VdvoemFilterChip(index == pack, { pack = index }, { Text(name) }, enabled = !saving)
            }
        }
        val pool = when (pack) { 1 -> home; 2 -> outside; else -> home + outside }
        Text(stringResource(Res.string.bingo_example, pool.first(), pool.last()), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth().padding(vertical = VdvoemSpacing.md),
            enabled = !saving, maxLines = 6, isError = error != null,
            label = { Text(stringResource(Res.string.bingo_custom)) },
            supportingText = { Text(if (error == null) stringResource(Res.string.bingo_hint, custom.size, size * size)
                else stringResource(error)) })
        VdvoemButton(onClick = { create(generate(month, size, pool, custom)) }, enabled = error == null && !saving) {
            Text(stringResource(Res.string.bingo_create, monthLabel(month)))
        }
    }
}

@Composable
private fun Play(board: Board, state: BingoState, pool: List<String>, clearError: () -> Unit, update: (BingoCell) -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    val largeText = LocalDensity.current.fontScale > 1.3f
    var list by rememberSaveable(largeText) { mutableStateOf(largeText) }
    VdvoemCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            if (board.full) Text(stringResource(Res.string.bingo_full), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(Res.string.bingo_progress, board.count, board.cells.size, board.lines.size),
                style = MaterialTheme.typography.titleMedium)
            LinearProgressIndicator(progress = { board.count.toFloat() / board.cells.size }, modifier = Modifier.fillMaxWidth())
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = VdvoemSpacing.xs
        val narrow = maxWidth < VdvoemSizes.minimumTouchTarget * board.size + gap * (board.size - 1)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            if (!narrow) VdvoemTextButton(onClick = { list = !list }) {
                Text(stringResource(if (list) Res.string.bingo_grid else Res.string.bingo_list))
            }
            val columns = if (list || narrow) 1 else board.size
            board.cells.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { cell ->
                        Tile(cell, cell.index in board.highlighted, columns == 1, Modifier.weight(1f).fillMaxHeight()) {
                            clearError()
                            selected = cell.index
                        }
                    }
                }
            }
        }
    }
    Text(stringResource(Res.string.bingo_open), style = MaterialTheme.typography.bodyMedium)
    val cell = board.cells.getOrNull(selected) ?: return
    val old = remember(selected) { cell }
    if (cell != old) {
        LaunchedEffect(cell) { selected = -1 }
    } else {
        CellDialog(cell, board, pool, state, { selected = -1; clearError() }, update)
    }
}

@Composable
private fun Tile(cell: BingoCell, line: Boolean, list: Boolean, modifier: Modifier, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    // Compose учитывает системный MotionDurationScale, включая отключение анимаций.
    val background by animateColorAsState(when {
        line -> colors.tertiaryContainer
        cell.done -> colors.secondaryContainer
        else -> colors.surfaceContainerHigh
    })
    val status = stringResource(when {
        line -> Res.string.bingo_line
        cell.done -> Res.string.bingo_done
        else -> Res.string.bingo_pending
    })
    Surface(onClick = open, modifier = modifier.semantics { stateDescription = status; role = Role.Button },
        color = background, shape = MaterialTheme.shapes.small,
        border = if (line) androidx.compose.foundation.BorderStroke(VdvoemSizes.borderThin, colors.tertiary) else null,
        contentColor = when { line -> colors.onTertiaryContainer; cell.done -> colors.onSecondaryContainer; else -> colors.onSurface }) {
        Column(Modifier.heightIn(min = if (list) VdvoemSizes.minimumTouchTarget else VdvoemSizes.avatarXl)
            .padding(VdvoemSpacing.xs), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (cell.done) Icon(Icons.Filled.Check, null, Modifier.size(VdvoemSizes.iconSm))
            Text(cell.text, textAlign = TextAlign.Center, style = if (list) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.labelMedium,
                maxLines = if (list) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CellDialog(cell: BingoCell, board: Board, pool: List<String>, state: BingoState, close: () -> Unit, update: (BingoCell) -> Unit) {
    var edit by rememberSaveable(cell.index) { mutableStateOf(false) }
    var text by rememberSaveable(cell.index) { mutableStateOf(cell.text) }
    val task = text.trim()
    val duplicate = board.cells.any { it.index != cell.index && it.text.equals(task, ignoreCase = true) }
    val enabled = !state.saving
    VdvoemAlertDialog(
        onDismissRequest = { if (enabled) close() },
        title = { Text(stringResource(Res.string.bingo_task, cell.index + 1)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                if (state.writeFailed) WriteError()
                if (edit) {
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), enabled = enabled,
                        label = { Text(stringResource(Res.string.bingo_edit)) }, maxLines = 5,
                        isError = duplicate || task.length > TASK_LIMIT,
                        supportingText = { Text(stringResource(if (duplicate) Res.string.bingo_duplicate else Res.string.bingo_long)) })
                    if (cell.done) Text(stringResource(Res.string.bingo_reset))
                } else {
                    Text(cell.text, style = MaterialTheme.typography.bodyLarge)
                    VdvoemTextButton({ edit = true }, enabled = enabled) { Text(stringResource(Res.string.bingo_edit)) }
                }
                VdvoemTextButton(onClick = {
                    text = pool.filter { idea -> idea != text && board.cells.none { it.text.equals(idea, true) } }.random()
                    edit = true
                }, enabled = enabled) { Text(stringResource(Res.string.bingo_replace)) }
            }
        },
        dismissButton = { VdvoemTextButton(close, enabled = enabled) { Text(stringResource(Res.string.bingo_close)) } },
        confirmButton = {
            VdvoemButton(onClick = { update(if (edit) cell.copy(text = task, done = false) else cell.copy(done = !cell.done)) },
                enabled = enabled && (!edit || validTask(task) && task != cell.text && !duplicate)) {
                Text(stringResource(when { edit -> Res.string.bingo_save; cell.done -> Res.string.bingo_undo; else -> Res.string.bingo_mark }))
            }
        }
    )
}

@Composable
private fun WriteError() {
    Text(stringResource(Res.string.bingo_write_error), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error)
}

@Preview
@Composable
private fun BingoSetupPreview() {
    VdvoemTheme { BingoScreen(BingoState(PreferenceAccess("a", "p", true)), { _, _ -> }, { _, _, _ -> }, {}, {}) }
}

@Preview
@Composable
private fun BingoBoardPreview() {
    VdvoemTheme(darkTheme = true) {
        val state = BingoState(PreferenceAccess("a", "p", true))
        val cells = stringArrayResource(Res.array.bingo_home).take(9).mapIndexed { i, task -> BingoCell(i, task, i % 4 == 0) }
        val board = Board("id", state.current, 3, cells)
        BingoScreen(state.copy(boards = mapOf(board.month to board)), { _, _ -> }, { _, _, _ -> }, {}, {})
    }
}
