package app.vdvoem.feature.support

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import app.vdvoem.core.ui.components.*
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.feature.support.resources.*
import app.vdvoem.feature.support.resources.Res as R
import org.jetbrains.compose.resources.stringResource

private val SupportField.hint get() = when (this) {
    SupportField.SAD -> R.string.support_sad_hint
    SupportField.ANGRY -> R.string.support_angry_hint
    SupportField.TIRED -> R.string.support_tired_hint
    SupportField.WORRIED -> R.string.support_worried_hint
    SupportField.ANXIOUS -> R.string.support_anxious_hint
    SupportField.ALONE -> R.string.support_alone_hint
    SupportField.CALM -> R.string.support_calm_hint
    SupportField.WORDS -> R.string.support_words_hint
    SupportField.AVOID -> R.string.support_avoid_hint
    SupportField.WISHES -> R.string.support_wishes_hint
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SupportDialogs(state: SupportState, cards: SupportCards, onAction: (SupportAction) -> Unit) {
    val cancel = { onAction(SupportAction.Cancel) }
    val draft = state.draft
    if (state.choosing || draft != null) {
        VdvoemModalBottomSheet(
            onDismissRequest = cancel,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            key(draft?.id) {
                Column(
                    modifier = Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                        .padding(horizontal = VdvoemSpacing.screenHorizontal).padding(bottom = VdvoemSpacing.xxl),
                    verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
                ) {
                    if (draft == null) TopicPicker(cards.guide, onAction)
                    else AnswerEditor(draft, cards, state, onAction)
                }
            }
        }
    }
    state.confirmation?.let { request ->
        val lastAnswer = cards.guide.answers.size + cards.guide.situations.size == 1
        val (title, message, button) = when (request) {
            Confirmation.CLEAR -> Triple(R.string.support_clear_title, R.string.support_clear_body, R.string.support_clear_action)
            Confirmation.REMOVE -> Triple(R.string.support_remove_title,
                if (lastAnswer) R.string.support_last_body else R.string.support_remove_body, R.string.support_remove_action)
        }
        VdvoemAlertDialog(
            onDismissRequest = cancel,
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)) {
                    SectionHeader(stringResource(title))
                    Text(stringResource(message))
                    state.error?.let { SaveError(it) }
                }
            },
            dismissButton = {
                VdvoemTextButton(onClick = cancel, enabled = !state.saving) { Text(stringResource(R.string.support_cancel)) }
            },
            confirmButton = {
                VdvoemTextButton(onClick = { onAction(SupportAction.Confirm) }, enabled = !state.saving) {
                    Text(stringResource(if (state.saving) R.string.support_saving else button))
                }
            }
        )
    }
}

@Composable
private fun TopicPicker(guide: SupportGuide, onAction: (SupportAction) -> Unit) {
    Text(stringResource(R.string.support_choose), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.support_optional), style = MaterialTheme.typography.bodyMedium)
    VdvoemOutlinedButton(onClick = { onAction(SupportAction.Edit(SupportDraft())) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.support_custom))
    }
    supportSections.forEach { (title, fields) ->
        val remaining = fields.filterNot { it in guide.answers }
        if (remaining.isNotEmpty()) {
            SectionHeader(stringResource(title))
            Column {
                remaining.forEach { field ->
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = VdvoemSizes.minimumTouchTarget)
                            .clickable(role = Role.Button) { onAction(SupportAction.Edit(SupportDraft(field))) }
                            .padding(vertical = VdvoemSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(field.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                }
            }
        }
    }
    VdvoemTextButton(onClick = { onAction(SupportAction.Cancel) }) { Text(stringResource(R.string.support_cancel)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnswerEditor(draft: SupportDraft, cards: SupportCards, state: SupportState, onAction: (SupportAction) -> Unit) {
    val existing = draft.field?.let { it in cards.guide.answers } ?: cards.guide.situations.any { it.id == draft.id }
    Text(stringResource(draft.field?.label ?: R.string.support_custom), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(draft.field?.hint ?: R.string.support_custom_hint), style = MaterialTheme.typography.bodyLarge)
    if (draft.field == null) {
        OutlinedTextField(
            value = draft.title, onValueChange = { onAction(SupportAction.Edit(draft.copy(title = it))) },
            label = { Text(stringResource(R.string.support_custom_label)) },
            singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            enabled = !state.saving, modifier = Modifier.fillMaxWidth()
        )
    }
    OutlinedTextField(
        value = draft.answer, onValueChange = { onAction(SupportAction.Edit(draft.copy(answer = it))) },
        label = { Text(stringResource(R.string.support_answer)) },
        minLines = 3, maxLines = 8, enabled = !state.saving, modifier = Modifier.fillMaxWidth()
    )
    Text(stringResource(cards.visibilityHint), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (state.confirmation == null) state.error?.let { SaveError(it) }
    VdvoemButton(
        onClick = { onAction(SupportAction.Save) }, enabled = draft.canSave && !state.saving,
        modifier = Modifier.fillMaxWidth()
    ) { Text(stringResource(when {
        state.saving -> R.string.support_saving
        cards.isLegacyPrivate -> R.string.support_save_both
        else -> R.string.support_save
    })) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        VdvoemTextButton(onClick = { onAction(SupportAction.Cancel) }, enabled = !state.saving) {
            Text(stringResource(R.string.support_cancel))
        }
        if (existing) {
            VdvoemTextButton(onClick = { onAction(SupportAction.Ask(Confirmation.REMOVE)) }, enabled = !state.saving) {
                Text(stringResource(R.string.support_remove))
            }
        }
    }
}

@Composable
internal fun SaveError(error: SupportError) {
    Text(
        stringResource(if (error == SupportError.TOO_LONG) R.string.support_too_long else R.string.support_save_error),
        color = adaptiveContentColor(MaterialTheme.colorScheme.error),
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}
