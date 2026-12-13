package app.vdvoem.feature.support

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.vdvoem.core.ui.components.EmptyState
import app.vdvoem.core.ui.components.InfoPill
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemButton
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemFilterChip
import app.vdvoem.core.ui.components.VdvoemTextButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.feature.support.resources.*
import app.vdvoem.feature.support.resources.Res as R
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal val SupportField.label: StringResource
    get() = when (this) {
        SupportField.SAD -> R.string.support_sad
        SupportField.ANGRY -> R.string.support_angry
        SupportField.TIRED -> R.string.support_tired
        SupportField.WORRIED -> R.string.support_worried
        SupportField.ANXIOUS -> R.string.support_anxious
        SupportField.ALONE -> R.string.support_alone
        SupportField.CALM -> R.string.support_calm
        SupportField.WORDS -> R.string.support_words
        SupportField.AVOID -> R.string.support_avoid
        SupportField.WISHES -> R.string.support_wishes
    }

internal val supportSections = listOf(
    R.string.support_moments to listOf(SupportField.SAD, SupportField.ANGRY, SupportField.TIRED,
        SupportField.WORRIED, SupportField.ANXIOUS, SupportField.ALONE),
    R.string.support_needs to listOf(SupportField.CALM, SupportField.WORDS, SupportField.AVOID, SupportField.WISHES)
)

@Composable
internal fun SupportScreen(state: SupportState, onAction: (SupportAction) -> Unit, modifier: Modifier = Modifier) {
    val cards = state.cards
    val partner = state.partnerPage
    val guide = if (partner) cards?.partner else cards?.guide
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = VdvoemSpacing.screenHorizontal, end = VdvoemSpacing.screenHorizontal,
            top = VdvoemSpacing.sm, bottom = VdvoemSpacing.listBottom
        ),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        if (cards == null) {
            item {
                if (state.error == SupportError.LOAD) {
                    EmptyState(
                        Icons.Filled.Refresh, stringResource(R.string.support_load_error),
                        stringResource(R.string.support_retry_hint), actionLabel = stringResource(R.string.support_retry),
                        onAction = { onAction(SupportAction.Retry) }
                    )
                } else {
                    Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            }
            return@LazyColumn
        }
        item(key = "pages") { GuideSelector(partner, onAction) }
        if (guide == null || guide.isEmpty) {
            item {
                EmptyState(
                    icon = Icons.Filled.VolunteerActivism,
                    title = stringResource(if (partner) R.string.support_partner_empty else R.string.support_start_title),
                    message = stringResource(when {
                        !partner && !cards.access.connected -> R.string.support_start_offline
                        !partner -> R.string.support_start_hint
                        cards.access.connected -> R.string.support_partner_pending
                        else -> R.string.support_partner_connect
                    }),
                    actionLabel = stringResource(if (partner) R.string.support_back_to_mine else R.string.support_start),
                    onAction = { onAction(if (partner) SupportAction.Page(false) else SupportAction.Choose) }
                )
            }
            return@LazyColumn
        }
        if (partner) {
            item { InfoPill(stringResource(R.string.support_read_only), icon = Icons.Filled.Visibility) }
        } else {
            item(key = "visibility") { VisibilityCard(cards, state, onAction) }
            item(key = "add") {
                VdvoemButton(onClick = { onAction(SupportAction.Choose) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(VdvoemSizes.iconMd))
                    Text(stringResource(R.string.support_add), Modifier.padding(start = VdvoemSpacing.sm))
                }
            }
        }
        supportSections.forEach { (title, fields) ->
            val answered = fields.filter { it in guide.answers }
            if (answered.isNotEmpty()) {
                item { SectionHeader(stringResource(title)) }
                items(answered, key = { it.name }) { field ->
                    val value = guide.answers.getValue(field)
                    AnswerCard(stringResource(field.label), value, onEdit = if (partner) null else {
                        { onAction(SupportAction.Edit(SupportDraft(field, answer = value))) }
                    })
                }
            }
        }
        if (guide.situations.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.support_situations)) }
            items(guide.situations, key = { "custom-${it.id}" }) { item ->
                AnswerCard(item.title, item.answer, onEdit = if (partner) null else {
                    { onAction(SupportAction.Edit(SupportDraft(id = item.id, title = item.title, answer = item.answer))) }
                })
            }
        }
        if (!partner) {
            item(key = "clear") {
                VdvoemTextButton(onClick = { onAction(SupportAction.Ask(Confirmation.CLEAR)) }) {
                    Text(stringResource(R.string.support_clear))
                }
            }
        }
    }
    if (cards != null && !partner) SupportDialogs(state, cards, onAction)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GuideSelector(partner: Boolean, onAction: (SupportAction) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        listOf(false, true).forEach { page ->
            val selected = partner == page
            VdvoemFilterChip(
                selected = selected,
                onClick = { onAction(SupportAction.Page(page)) },
                label = { Text(stringResource(if (page) R.string.support_partner else R.string.support_mine)) },
                leadingIcon = if (selected) {
                    { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(VdvoemSizes.iconSm)) }
                } else null,
                modifier = Modifier.heightIn(min = VdvoemSizes.minimumTouchTarget)
            )
        }
    }
}

internal val SupportCards.visibilityHint: StringResource
    get() = when {
        isLegacyPrivate && !access.connected -> R.string.support_legacy_future
        isLegacyPrivate -> R.string.support_legacy_hint
        !access.connected -> R.string.support_future_hint
        else -> R.string.support_shared_hint
    }

@Composable
private fun VisibilityCard(cards: SupportCards, state: SupportState, onAction: (SupportAction) -> Unit) {
    VdvoemCard(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
        InfoPill(
            text = stringResource(if (cards.isLegacyPrivate) R.string.support_private else R.string.support_shared),
            icon = if (cards.isLegacyPrivate) Icons.Filled.Lock else Icons.Filled.People
        )
        Text(stringResource(cards.visibilityHint), style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = VdvoemSpacing.sm))
        if (cards.isLegacyPrivate) {
            val savingExisting = state.draft == null && state.confirmation == null
            if (savingExisting) state.error?.let { SaveError(it) }
            VdvoemTextButton(onClick = { onAction(SupportAction.SaveExisting) }, enabled = !state.saving) {
                Text(stringResource(if (savingExisting && state.saving) R.string.support_saving else R.string.support_save_both))
            }
        }
    }
}

@Composable
private fun AnswerCard(title: String, answer: String, onEdit: (() -> Unit)?) {
    VdvoemCard(onClick = onEdit) {
        Row(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() },
                color = adaptiveContentColor(MaterialTheme.colorScheme.tertiary)
            )
            if (onEdit != null) {
                Icon(Icons.Filled.Edit, stringResource(R.string.support_edit), Modifier.size(VdvoemSizes.iconMd))
            }
        }
        Spacer(Modifier.height(VdvoemSpacing.sm))
        Text(answer, style = MaterialTheme.typography.bodyLarge)
    }
}
