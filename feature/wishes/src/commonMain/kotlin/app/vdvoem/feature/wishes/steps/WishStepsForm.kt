package app.vdvoem.feature.wishes.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Density
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishStep
import app.vdvoem.core.domain.model.WishStepAssignee
import app.vdvoem.core.domain.model.WishStepsCodec
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.components.*
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.feature.wishes.resources.*
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

private val stepsSaver = Saver<List<WishStep>, String>(
    save = { WishStepsCodec.encode(it) },
    restore = { WishStepsCodec.decode(it) }
)

/** Черновик живёт в форме желания. Отмена формы отменяет и все правки шагов. */
@Composable
fun rememberWishSteps(wish: Wish?): MutableState<List<WishStep>> =
    rememberSaveable(wish?.id, stateSaver = stepsSaver) { mutableStateOf(wish?.steps.orEmpty()) }

@Composable
fun WishStepsCard(steps: List<WishStep>, modifier: Modifier = Modifier) {
    if (steps.isEmpty()) return
    val progress = steps.progress()
    Column(
        modifier.fillMaxWidth().padding(vertical = VdvoemSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
    ) {
        Text(
            stringResource(Res.string.steps_progress, progress.completed, progress.total),
            style = MaterialTheme.typography.labelLarge
        )
        LinearProgressIndicator(
            progress = { progress.fraction },
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
            color = adaptiveContentColor(MaterialTheme.colorScheme.tertiary)
        )
    }
}

@Composable
fun WishStepsForm(
    steps: List<WishStep>,
    onStepsChange: (List<WishStep>) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        SectionHeader(stringResource(Res.string.steps_title))
        WishStepsCard(steps)
        if (steps.isNotEmpty()) {
            Text(
                stringResource(if (steps.canCompleteWish()) Res.string.steps_complete else Res.string.steps_hint),
                style = MaterialTheme.typography.bodySmall
            )
        }
        steps.forEachIndexed { index, step ->
            key(step.id) {
                StepRow(
                    step = step,
                    onCheckedChange = { onStepsChange(steps.setStepDone(step.id, it)) },
                    onEdit = {
                        focus.clearFocus()
                        editingId = step.id
                    },
                    onDelete = { deletingId = step.id },
                    onMoveUp = if (index > 0) {
                        { onStepsChange(steps.moveStep(step.id, index - 1)) }
                    } else null,
                    onMoveDown = if (index < steps.lastIndex) {
                        { onStepsChange(steps.moveStep(step.id, index + 1)) }
                    } else null
                )
            }
        }
        VdvoemOutlinedButton(
            onClick = {
                focus.clearFocus()
                editingId = ""
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(Res.string.steps_add))
        }
    }
    editingId?.let { id ->
        val initial = if (id.isEmpty()) WishStep("", "") else steps.find { it.id == id } ?: return@let
        StepEditor(
            step = initial,
            onDismiss = { editingId = null },
            onSave = {
                onStepsChange(steps.saveStep(it))
                editingId = null
            }
        )
    }
    steps.find { it.id == deletingId }?.let { step ->
        VdvoemAlertDialog(
            onDismissRequest = { deletingId = null },
            title = { Text(stringResource(Res.string.steps_delete_title)) },
            text = { Text(step.title, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                VdvoemButton(
                    onClick = {
                        onStepsChange(steps.removeStep(step.id))
                        deletingId = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(Res.string.wishes_delete_confirm)) }
            },
            dismissButton = {
                VdvoemTextButton(onClick = { deletingId = null }) { Text(stringResource(Res.string.wishes_cancel)) }
            }
        )
    }
}

@Composable
private fun StepRow(
    step: WishStep,
    onCheckedChange: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = VdvoemSizes.minimumTouchTarget)
                .clip(MaterialTheme.shapes.small)
                .toggleable(step.done, role = Role.Checkbox, onValueChange = onCheckedChange),
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VdvoemCheckbox(checked = step.done, onCheckedChange = null)
            Column {
                Text(
                    step.title,
                    style = MaterialTheme.typography.bodyMedium,
                    textDecoration = if (step.done) TextDecoration.LineThrough else null
                )
                Text(stringResource(step.assignee.label()), style = MaterialTheme.typography.bodySmall)
                step.dueAt?.let { Text(stepDueLabel(it), style = MaterialTheme.typography.bodySmall) }
            }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Default.MoreVert, stringResource(Res.string.steps_actions, step.title))
            }
            VdvoemDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                listOf(
                    Res.string.steps_edit to onEdit,
                    Res.string.steps_up to onMoveUp,
                    Res.string.steps_down to onMoveDown,
                    Res.string.wishes_delete_confirm to onDelete
                ).forEach { (label, action) ->
                    if (action != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            onClick = {
                                menu = false
                                action()
                            }
                        )
                    }
                }
            }
        }
    }
}

internal fun WishStepAssignee.label() = when (this) {
    WishStepAssignee.BOTH -> Res.string.steps_both
    WishStepAssignee.AUTHOR -> Res.string.steps_author
    WishStepAssignee.PARTNER -> Res.string.steps_partner
}

@Composable
internal fun stepDueLabel(dueAt: Long) =
    stringResource(Res.string.steps_due, Dates.format(Dates.toLocalDate(dueAt)))

private fun previewSteps() = listOf(
    WishStep("1", "Выбрать маршрут", done = true),
    WishStep("2", "Забронировать дом у озера", WishStepAssignee.PARTNER, 1798761600000L)
)

@Preview(name = "Шаги · карточка", widthDp = 320)
@Composable
private fun WishStepsCardPreview() {
    VdvoemTheme(darkTheme = false) { VdvoemCard { WishStepsCard(previewSteps()) } }
}

@Preview(name = "Шаги · форма", widthDp = 320)
@Composable
private fun WishStepsFormPreview() {
    VdvoemTheme(darkTheme = true) { VdvoemCard { WishStepsForm(previewSteps(), {}) } }
}

@Preview(name = "Шаги · крупный текст", widthDp = 320)
@Composable
private fun WishStepsLargePreview() {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
        VdvoemTheme(darkTheme = false) { VdvoemCard { WishStepsForm(previewSteps(), {}) } }
    }
}
