package app.vdvoem.ui.presents

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.ui.components.EmptyState
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemAlertDialog
import app.vdvoem.core.ui.components.VdvoemButton
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemOutlinedButton
import app.vdvoem.core.ui.components.VdvoemSurface
import app.vdvoem.core.ui.components.VdvoemTextButton
import app.vdvoem.core.ui.platform.PlatformBackHandler
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.core.ui.theme.appBackgroundColor
import app.vdvoem.core.ui.theme.modernDesignEnabled
import app.vdvoem.resources.*
import app.vdvoem.resources.Res as R
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview
import org.koin.compose.viewmodel.koinViewModel

private typealias PreferenceChange = PreferenceFields.() -> PreferenceFields

@Composable
fun PreferencesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PreferencesViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showPartner by rememberSaveable { mutableStateOf(false) }

    PlatformBackHandler {
        when {
            state.isSaving -> Unit
            state.confirmSharing -> viewModel.cancelSharingConfirmation()
            !showPartner && state.isEditing -> viewModel.closeEditor()
            else -> {
                viewModel.closeEditor()
                onBack()
            }
        }
    }

    PreferencesContent(
        state = state,
        showPartner = showPartner,
        onSelectPartner = { partner ->
            if (partner != showPartner) viewModel.closeEditor()
            showPartner = partner
        },
        onBack = {
            viewModel.closeEditor()
            onBack()
        },
        onEdit = viewModel::editOwn,
        onCloseEditor = viewModel::closeEditor,
        onFieldsChange = viewModel::updateFields,
        onSave = viewModel::save,
        onRetryLoad = viewModel::retryLoad,
        onConfirmSave = viewModel::confirmSave,
        onCancelConfirmation = viewModel::cancelSharingConfirmation,
        modifier = modifier
    )
}

@Composable
private fun PreferencesContent(
    state: PreferencesUiState,
    showPartner: Boolean,
    onSelectPartner: (Boolean) -> Unit,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onCloseEditor: () -> Unit,
    onFieldsChange: (PreferenceChange) -> Unit,
    onSave: () -> Unit,
    onRetryLoad: () -> Unit,
    onConfirmSave: () -> Unit,
    onCancelConfirmation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ownTitle = stringResource(R.string.preferences_own)
    val partnerTitle = stringResource(R.string.preferences_partner)
    VdvoemSurface(modifier = modifier.fillMaxSize(), color = appBackgroundColor()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // Контейнер уже ограничен панелями Scaffold. Учитываем только перекрытие формы.
                .recalculateWindowInsets()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = VdvoemSpacing.screenHorizontal,
                    end = VdvoemSpacing.screenHorizontal,
                    top = VdvoemSpacing.sm,
                    bottom = VdvoemSpacing.listBottom
                ),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.lg)
        ) {
            VdvoemTextButton(
                onClick = onBack,
                enabled = !state.isSaving,
                modifier = Modifier.fillMaxWidth().preferenceTouchTarget()
            ) {
                Text(stringResource(R.string.preferences_back_to_presents), textAlign = TextAlign.Center)
            }
            Text(
                text = stringResource(R.string.preferences_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                PreferenceChoiceButton(
                    title = ownTitle,
                    selected = !showPartner,
                    enabled = !state.isSaving,
                    onClick = { onSelectPartner(false) }
                )
                PreferenceChoiceButton(
                    title = partnerTitle,
                    selected = showPartner,
                    enabled = !state.isSaving,
                    onClick = { onSelectPartner(true) }
                )
            }

            Text(
                text = stringResource(R.string.preferences_offline_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = adaptiveContentColor(MaterialTheme.colorScheme.onSurfaceVariant)
            )
            if (state.access != null && !state.access.connected) {
                Text(
                    text = stringResource(R.string.preferences_unpaired_hint),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (state.isLoading) {
                PreferenceProgress(R.string.preferences_loading)
            }
            if (state.loadFailed) {
                PreferenceLoadError(onRetryLoad)
            }
            if (state.sessionChanged) {
                Text(
                    text = stringResource(R.string.preferences_session_changed),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            if (state.saved && !showPartner) {
                Text(
                    text = stringResource(R.string.preferences_saved),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }

            when {
                state.isLoading || state.loadFailed -> Unit
                showPartner && state.access != null -> {
                    SectionHeader(partnerTitle)
                    Text(
                        text = stringResource(R.string.preferences_partner_read_only),
                        style = MaterialTheme.typography.bodyMedium,
                        color = adaptiveContentColor(MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                    PreferencesReadCard(
                        fields = state.partner?.fields ?: PreferenceFields(),
                        own = false,
                        connected = state.access.connected,
                        canEdit = false,
                        hasDraft = false,
                        onEdit = onEdit
                    )
                }
                !showPartner && state.isEditing && state.draft != null -> {
                    PreferencesForm(
                        draft = state.draft,
                        isSaving = state.isSaving,
                        saveFailed = state.saveFailed,
                        canSave = state.canSave,
                        onFieldsChange = onFieldsChange,
                        onSave = onSave,
                        onClose = onCloseEditor
                    )
                }
                !showPartner && state.access != null -> {
                    SectionHeader(ownTitle)
                    PreferencesReadCard(
                        fields = state.own?.fields ?: PreferenceFields(),
                        own = true,
                        connected = state.access.connected,
                        canEdit = state.canEdit,
                        hasDraft = state.draft != null,
                        onEdit = onEdit
                    )
                }
            }
        }
    }
    if (state.confirmSharing) {
        PreferenceSharingConfirmation(
            connected = state.access?.connected == true,
            onConfirm = onConfirmSave,
            onCancel = onCancelConfirmation
        )
    }
}

@Composable
private fun PreferenceChoiceButton(title: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val modifier = Modifier.fillMaxWidth().preferenceTouchTarget().semantics {
        this.selected = selected
    }
    if (selected) {
        VdvoemButton(onClick = onClick, modifier = modifier, enabled = enabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                Icon(Icons.Filled.Check, contentDescription = null)
                Text(title, textAlign = TextAlign.Center)
            }
        }
    } else {
        VdvoemOutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled) {
            Text(title, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun PreferencesReadCard(
    fields: PreferenceFields,
    own: Boolean,
    connected: Boolean,
    canEdit: Boolean,
    hasDraft: Boolean,
    onEdit: () -> Unit
) {
    val pairs = fields.pairedRows().filter { it.left.value.isNotBlank() || it.right.value.isNotBlank() }
    val entries = listOf(
        R.string.preferences_field_avoid to fields.avoid,
        R.string.preferences_field_note to fields.note
    ).filter { (_, value) -> value.isNotBlank() }
    val empty = pairs.isEmpty() && entries.isEmpty()
    val editLabel = stringResource(
        when {
            hasDraft -> R.string.preferences_resume_draft
            empty -> R.string.preferences_fill
            else -> R.string.preferences_edit
        }
    )
    if (empty) {
        EmptyState(
            icon = Icons.Filled.Favorite,
            title = stringResource(
                if (own) R.string.preferences_own_empty_title else R.string.preferences_partner_empty_title
            ),
            message = stringResource(
                when {
                    own -> R.string.preferences_own_empty_message
                    !connected -> R.string.preferences_partner_unpaired_message
                    else -> R.string.preferences_partner_empty_message
                }
            ),
            actionLabel = editLabel.takeIf { own && canEdit },
            onAction = onEdit.takeIf { own && canEdit }
        )
    } else {
        pairs.forEach { PreferencePairRow(it) }
        entries.forEach { (label, value) ->
            PreferenceValueCard(label, value)
        }
        if (own) {
            VdvoemButton(
                onClick = onEdit,
                enabled = canEdit,
                modifier = Modifier.fillMaxWidth().preferenceTouchTarget()
            ) {
                Text(editLabel, textAlign = TextAlign.Center)
            }
        }
    }
    if (own && hasDraft) {
        Text(
            text = stringResource(R.string.preferences_draft_kept),
            style = MaterialTheme.typography.bodyMedium,
            color = adaptiveContentColor(MaterialTheme.colorScheme.onSurfaceVariant)
        )
    }
}

@Composable
private fun PreferenceValueCard(
    label: StringResource, value: String, modifier: Modifier = Modifier, wrapped: WrappedLabel? = null
) {
    val card = modifier.semantics(mergeDescendants = true) {}
    if (wrapped != null) {
        VdvoemSurface(modifier = card, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            WrappedPreferenceContent(label, wrapped) { Text(value, style = MaterialTheme.typography.bodyLarge) }
        }
    } else VdvoemCard(modifier = card) {
        Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)) {
            Text(
                text = stringResource(label),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private class PreferenceCell(
    val label: StringResource,
    val value: String,
    val replace: PreferenceFields.(String) -> PreferenceFields
)

private class PreferencePair(val title: StringResource?, val left: PreferenceCell, val right: PreferenceCell)

private class WrappedLabel(val style: TextStyle, val lines: Int, val inset: Dp)

/** У многострочной плавающей подписи Material 3 часть текста оказывается за границей поля. */
@Composable
private fun wrappedLabel(cells: List<PreferenceCell>, cellWidth: Int): WrappedLabel? {
    val inset = if (modernDesignEnabled()) VdvoemSpacing.lg else VdvoemSpacing.xl
    val density = LocalDensity.current
    fun available(padding: Dp) = (cellWidth - with(density) { padding.roundToPx() } * 2).coerceAtLeast(1)
    val labels = cells.map { stringResource(it.label) }
    val measurer = rememberTextMeasurer()
    val type = MaterialTheme.typography
    if (labels.all { measurer.measure(it, type.bodyLarge).size.width <= available(inset) }) return null
    val style = type.bodySmall.copy(fontWeight = type.titleSmall.fontWeight)
    // Сначала уменьшаем боковой отступ, если иначе придётся разрывать даже одно слово.
    val wordWidth = labels.flatMap { it.split(' ') }.maxOf { measurer.measure(it, style).size.width }
    val padding = if (wordWidth > available(inset)) VdvoemSpacing.sm else inset
    val bounds = Constraints(maxWidth = available(padding))
    val lines = labels.maxOf { measurer.measure(it, style, constraints = bounds).lineCount }
    return WrappedLabel(style, lines, padding)
}

/** Общая сетка редактора и обеих карточек. Прежние значения всегда остаются слева. */
private fun PreferenceFields.pairedRows() = listOf(
    PreferencePair(
        null,
        PreferenceCell(R.string.preferences_field_clothing, clothingSize) { copy(clothingSize = it) },
        PreferenceCell(R.string.preferences_field_shoes, shoeSize) { copy(shoeSize = it) }
    ),
    PreferencePair(
        R.string.preferences_field_treats,
        PreferenceCell(R.string.preferences_field_likes, treats) { copy(treats = it) },
        PreferenceCell(R.string.preferences_field_dislikes, dislikedTreats) { copy(dislikedTreats = it) }
    ),
    PreferencePair(
        R.string.preferences_field_flowers,
        PreferenceCell(R.string.preferences_field_likes, flowers) { copy(flowers = it) },
        PreferenceCell(R.string.preferences_field_dislikes, dislikedFlowers) { copy(dislikedFlowers = it) }
    ),
    PreferencePair(
        R.string.preferences_field_fragrances,
        PreferenceCell(R.string.preferences_field_likes, fragrances) { copy(fragrances = it) },
        PreferenceCell(R.string.preferences_field_dislikes, dislikedFragrances) { copy(dislikedFragrances = it) }
    )
)

@Composable
private fun PreferencePairRow(
    pair: PreferencePair,
    enabled: Boolean = true,
    onFieldsChange: ((PreferenceChange) -> Unit)? = null
) {
    val title = pair.title?.let { stringResource(it) }
    val cells = listOf(pair.left, pair.right)
    Column(
        modifier = Modifier.fillMaxWidth().semantics { isTraversalGroup = true },
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
    ) {
        if (title != null) SectionHeader(title)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // После округления dp нечётный пиксель остаётся в промежутке между полями.
            val gap = with(LocalDensity.current) {
                val spacing = VdvoemSpacing.sm.roundToPx()
                spacing + (constraints.maxWidth - spacing) % 2
            }
            val wrapped = if (title == null) null else wrappedLabel(cells, (constraints.maxWidth - gap) / 2)
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(with(LocalDensity.current) { gap.toDp() })
            ) {
                cells.forEach { field ->
                    val cell = Modifier.weight(1f).fillMaxHeight()
                    if (onFieldsChange == null) {
                        val value = if (title != null && field.value.isBlank()) {
                            stringResource(R.string.preferences_empty_value)
                        } else field.value
                        PreferenceValueCard(field.label, value, cell, wrapped)
                    } else if (wrapped != null) {
                        PreferenceWrappedField(field, title, wrapped, enabled, cell) { value ->
                            onFieldsChange { field.replace(this, value) }
                        }
                    } else {
                        PreferenceTextField(
                            value = field.value,
                            label = field.label,
                            enabled = enabled,
                            modifier = cell,
                            showCounter = false,
                            category = title,
                            onValueChange = { value -> onFieldsChange { field.replace(this, value) } }
                        )
                    }
                }
            }
        }
        // Подсказки внутри полей сместили бы нижнюю границу одной из рамок.
        if (onFieldsChange != null) cells.forEach { field ->
            if (field.value.length > MAX_PREFERENCE_FIELD_CHARS) {
                PreferencePairError(field, title)
            }
        }
    }
}

@Composable
private fun preferenceLabel(category: String?, label: StringResource): String =
    if (category == null) stringResource(label)
    else stringResource(R.string.preferences_category_label, category, stringResource(label))

@Composable
private fun WrappedPreferenceContent(
    label: StringResource,
    wrapped: WrappedLabel,
    editing: Boolean = false,
    content: @Composable () -> Unit
) {
    Column(
        Modifier.padding(horizontal = wrapped.inset, vertical = VdvoemSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
    ) {
        Text(
            stringResource(label), style = wrapped.style, minLines = wrapped.lines,
            color = adaptiveContentColor(MaterialTheme.colorScheme.onSurfaceVariant),
            modifier = if (editing) Modifier.clearAndSetSemantics {} else Modifier.semantics { heading() }
        )
        content()
    }
}

@Composable
private fun PreferenceWrappedField(
    field: PreferenceCell, category: String?, wrapped: WrappedLabel, enabled: Boolean,
    modifier: Modifier, onValueChange: (String) -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val error = field.value.length > MAX_PREFERENCE_FIELD_CHARS
    val colors = OutlinedTextFieldDefaults.colors()
    val name = preferenceLabel(category, field.label)
    BasicTextField(
        value = field.value,
        onValueChange = onValueChange,
        modifier = modifier.semantics(mergeDescendants = true) { text = AnnotatedString(name) },
        enabled = enabled,
        interactionSource = interaction,
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            color = if (enabled) colors.unfocusedTextColor else colors.disabledTextColor
        ),
        cursorBrush = SolidColor(if (error) colors.errorCursorColor else colors.cursorColor),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorationBox = { input ->
            Box(Modifier.fillMaxSize()) {
                OutlinedTextFieldDefaults.Container(enabled, error, interaction, Modifier.matchParentSize())
                WrappedPreferenceContent(field.label, wrapped, editing = true, content = input)
            }
        }
    )
}

@Composable
private fun PreferencePairError(field: PreferenceCell, category: String?) {
    Text(
        text = stringResource(
            R.string.preferences_pair_limit_error, preferenceLabel(category, field.label),
            field.value.length, MAX_PREFERENCE_FIELD_CHARS
        ),
        color = adaptiveContentColor(MaterialTheme.colorScheme.error),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Composable
private fun PreferencesForm(
    draft: PreferenceDraft,
    isSaving: Boolean,
    saveFailed: Boolean,
    canSave: Boolean,
    onFieldsChange: (PreferenceChange) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit
) {
    SectionHeader(stringResource(R.string.preferences_edit_title))
    VdvoemCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            Text(stringResource(R.string.preferences_sharing_hint), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.preferences_optional_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = adaptiveContentColor(MaterialTheme.colorScheme.onSurfaceVariant)
            )
        }
    }
    val fields = draft.fields
    fields.pairedRows().forEach { PreferencePairRow(it, enabled = !isSaving, onFieldsChange = onFieldsChange) }
    PreferenceTextField(
        value = fields.avoid,
        label = R.string.preferences_field_avoid,
        enabled = !isSaving,
        onValueChange = { value -> onFieldsChange { copy(avoid = value) } }
    )
    PreferenceTextField(
        value = fields.note,
        label = R.string.preferences_field_note,
        enabled = !isSaving,
        onValueChange = { value -> onFieldsChange { copy(note = value) } }
    )
    if (isSaving) {
        PreferenceProgress(R.string.preferences_saving)
    }
    if (saveFailed) {
        Text(
            text = stringResource(R.string.preferences_save_error),
            color = adaptiveContentColor(MaterialTheme.colorScheme.error),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
    VdvoemButton(
        onClick = onSave,
        enabled = canSave && !isSaving,
        modifier = Modifier.fillMaxWidth().preferenceTouchTarget()
    ) {
        Text(
            stringResource(if (saveFailed) R.string.preferences_retry_save else R.string.preferences_save),
            textAlign = TextAlign.Center
        )
    }
    VdvoemTextButton(
        onClick = onClose,
        enabled = !isSaving,
        modifier = Modifier.fillMaxWidth().preferenceTouchTarget()
    ) {
        Text(stringResource(R.string.preferences_back_to_card), textAlign = TextAlign.Center)
    }
}

@Composable
private fun PreferenceTextField(
    value: String,
    label: StringResource,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    showCounter: Boolean = true,
    category: String? = null
) {
    val exceedsLimit = value.length > MAX_PREFERENCE_FIELD_CHARS
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        isError = exceedsLimit,
        label = {
            // При переходе между одноимёнными полями экранный диктор сообщает и категорию.
            val labelModifier = if (category == null) Modifier else {
                val name = preferenceLabel(category, label)
                Modifier.clearAndSetSemantics { text = AnnotatedString(name) }
            }
            Text(stringResource(label), modifier = labelModifier)
        },
        supportingText = if (!showCounter) null else {
            {
                Text(
                    stringResource(
                        if (exceedsLimit) R.string.preferences_field_limit_error else R.string.preferences_field_limit,
                        value.length,
                        MAX_PREFERENCE_FIELD_CHARS
                    )
                )
            }
        },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
    )
}

@Composable
private fun PreferenceProgress(label: StringResource) {
    Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}

@Composable
private fun PreferenceLoadError(onRetry: () -> Unit) {
    VdvoemCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            Text(
                text = stringResource(R.string.preferences_load_error),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            VdvoemOutlinedButton(
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth().preferenceTouchTarget()
            ) {
                Text(stringResource(R.string.preferences_retry_load), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun PreferenceSharingConfirmation(connected: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit) {
    VdvoemAlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.preferences_sharing_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
            ) {
                Text(stringResource(R.string.preferences_sharing_hint))
                if (!connected) Text(stringResource(R.string.preferences_unpaired_hint))
            }
        },
        confirmButton = {
            VdvoemTextButton(onClick = onConfirm) {
                Text(stringResource(R.string.preferences_save))
            }
        },
        dismissButton = {
            VdvoemTextButton(onClick = onCancel) {
                Text(stringResource(R.string.preferences_keep_editing))
            }
        }
    )
}

@Composable
private fun Modifier.preferenceTouchTarget(): Modifier =
    heightIn(min = VdvoemSizes.touchTarget.coerceAtLeast(VdvoemSizes.minimumTouchTarget))

@Preview(name = "Предпочтения · светлая", widthDp = 360, heightDp = 800, locale = "ru")
@Composable
private fun PreferencesLightPreview() = PreferencesPreview()

@Preview(name = "Предпочтения · тёмная", widthDp = 360, heightDp = 800, locale = "ru")
@Composable
private fun PreferencesDarkPreview() = PreferencesPreview(dark = true)

@Preview(name = "Предпочтения · шрифт 2×", widthDp = 360, heightDp = 800, locale = "ru")
@Composable
private fun PreferencesLargeTextPreview() = PreferencesPreview(largeText = true)

@Preview(name = "Форма · светлая", widthDp = 360, heightDp = 800, locale = "ru")
@Composable
private fun PreferencesFormLightPreview() = PreferencesPreview(editing = true)

@Preview(name = "Форма · тёмная · шрифт 2×", widthDp = 360, heightDp = 800, locale = "ru")
@Composable
private fun PreferencesFormDarkLargePreview() = PreferencesPreview(dark = true, largeText = true, editing = true)

@Preview(name = "Форма · альбомная · шрифт 2×", widthDp = 780, heightDp = 360, locale = "ru")
@Composable
private fun PreferencesFormLandscapePreview() = PreferencesPreview(largeText = true, editing = true)

@Preview(name = "Партнёр · пусто", widthDp = 360, heightDp = 800, locale = "ru")
@Composable
private fun PreferencesPartnerEmptyPreview() = PreferencesPreview(partner = true)

@Preview(name = "Парные поля · узкий экран", widthDp = 320, locale = "ru")
@Composable
private fun PreferencePairsPreview() {
    VdvoemTheme {
        VdvoemSurface(color = appBackgroundColor()) {
            Column(
                modifier = Modifier.padding(VdvoemSpacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.lg)
            ) {
                val pairs = PreferenceFields(
                    clothingSize = "M / 46\nEU 40", shoeSize = "39", treats = "Шоколад, мармелад",
                    dislikedTreats = "Халва", dislikedFlowers = "Лилии", fragrances = "Ваниль"
                ).pairedRows()
                pairs.forEach { PreferencePairRow(it) }
                pairs.forEach { PreferencePairRow(it, onFieldsChange = {}) }
            }
        }
    }
}

@Preview(name = "Paired fields · large text", widthDp = 320, locale = "en")
@Composable
private fun PreferencePairsLargePreview() {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
        PreferencePairsPreview()
    }
}

@Preview(name = "Ошибка загрузки", widthDp = 360, heightDp = 800, locale = "ru")
@Composable
private fun PreferencesErrorPreview() = PreferencesPreview(loadFailed = true)

@Preview(name = "Первое сохранение · тёмная", widthDp = 360, heightDp = 800, locale = "ru")
@Composable
private fun PreferenceSharingPreview() {
    VdvoemTheme(darkTheme = true) {
        PreferenceSharingConfirmation(connected = false, onConfirm = {}, onCancel = {})
    }
}

@Composable
private fun PreferencesPreview(
    dark: Boolean = false,
    largeText: Boolean = false,
    editing: Boolean = false,
    partner: Boolean = false,
    loadFailed: Boolean = false
) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, if (largeText) 2f else density.fontScale)) {
        VdvoemTheme(darkTheme = dark) {
            val fields = PreferenceFields(
                clothingSize = "M / 46", shoeSize = "39", treats = "Тёмный шоколад", dislikedTreats = "Халва",
                flowers = "Пионы", dislikedFlowers = "Лилии", fragrances = "Ваниль", avoid = "Свечи"
            )
            PreferencesContent(
                state = PreferencesUiState(
                    own = PartnerPreferences(
                        id = "own",
                        pairId = "pair",
                        ownerDeviceId = "me",
                        fields = fields,
                        updatedAt = 1L
                    ),
                    access = PreferenceAccess(ownerDeviceId = "me", pairId = "pair", connected = true),
                    draft = PreferenceDraft("me", "pair", fields).takeIf { editing },
                    isEditing = editing,
                    isLoading = false,
                    loadFailed = loadFailed,
                    saveFailed = editing
                ),
                showPartner = partner,
                onSelectPartner = {},
                onBack = {},
                onEdit = {},
                onCloseEditor = {},
                onFieldsChange = {},
                onSave = {},
                onRetryLoad = {},
                onConfirmSave = {},
                onCancelConfirmation = {}
            )
        }
    }
}
