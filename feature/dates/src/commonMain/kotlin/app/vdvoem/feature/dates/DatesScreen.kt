package app.vdvoem.feature.dates

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.ui.components.*
import app.vdvoem.core.ui.platform.rememberPlatformActions
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.feature.dates.resources.*
import app.vdvoem.feature.dates.resources.Res as R
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@Composable
internal fun DatesScreen(state: DatesUiState, onAction: (DatesAction) -> Unit, modifier: Modifier = Modifier) {
    val snackbar = remember { SnackbarHostState() }
    val writeError = stringResource(R.string.dates_write_error)
    val showError = state.writeFailed && state.editor == null
    LaunchedEffect(showError) {
        if (showError) {
            snackbar.showSnackbar(writeError)
            onAction(DatesAction.ClearError)
        }
    }
    var removing by remember(state.collection?.access) { mutableStateOf<SharedDate?>(null) }
    val list = rememberLazyListState()
    LaunchedEffect(state.shownCount) {
        if (state.shownCount > 0 && state.randomIdea != null) {
            // При крупном шрифте результат может оказаться за нижней границей экрана.
            val button = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "pick" }
            if (button != null) list.animateScrollToItem(button.index)
        }
    }
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(), state = list,
            contentPadding = PaddingValues(
                start = VdvoemSpacing.screenHorizontal, end = VdvoemSpacing.screenHorizontal,
                top = VdvoemSpacing.sm, bottom = VdvoemSpacing.listBottom
            ),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
        ) {
            item("heading") {
                SectionHeader(stringResource(R.string.dates_title)) {
                    VdvoemOutlinedButton(onClick = { onAction(DatesAction.Edit()) }, enabled = state.canWrite) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(VdvoemSpacing.xs))
                        Text(stringResource(R.string.dates_add))
                    }
                }
            }
            item("summary") {
                Text(
                    stringResource(R.string.dates_subtitle), style = MaterialTheme.typography.bodyMedium,
                    color = adaptiveContentColor(MaterialTheme.colorScheme.onSurfaceVariant)
                )
            }
            if (state.loadFailed) {
                item("retry") {
                    VdvoemCard {
                        Text(stringResource(R.string.dates_load_error))
                        VdvoemTextButton(onClick = { onAction(DatesAction.Retry) }) {
                            Text(stringResource(R.string.dates_retry))
                        }
                    }
                }
            } else if (state.collection == null) {
                item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            item("filters") {
                DateFilterPanel(state.filters) { onAction(DatesAction.Filter(it)) }
            }
            if (state.ideas.isNotEmpty()) {
                item("pick") {
                    VdvoemButton(onClick = { onAction(DatesAction.Pick) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Shuffle, contentDescription = null)
                        Spacer(Modifier.width(VdvoemSpacing.sm))
                        Text(stringResource(R.string.dates_show_idea))
                    }
                }
                state.randomIdea?.let { picked ->
                    item("picked-${picked.id}") {
                        DateCard(picked, state, onAction, { removing = it }, highlighted = true)
                    }
                }
                item("count") {
                    SectionHeader(
                        stringResource(R.string.dates_all_ideas, state.ideas.size),
                        Modifier.padding(top = VdvoemSpacing.sm)
                    )
                }
                items(state.ideas, key = { it.id }) { idea ->
                    DateCard(idea, state, onAction, { removing = it })
                }
            } else if (state.collection != null) {
                item("empty") {
                    EmptyState(
                        icon = Icons.Filled.FavoriteBorder,
                        title = stringResource(R.string.dates_empty),
                        message = stringResource(if (state.filters.favoritesOnly) R.string.dates_empty_favorites else R.string.dates_empty_hint),
                        actionLabel = stringResource(R.string.dates_reset),
                        onAction = { onAction(DatesAction.Filter(DateFilters())) }
                    )
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    state.editor?.let { editor ->
        key(editor.original?.id) { DateEditorSheet(editor, state, onAction) }
    }
    removing?.let { idea ->
        VdvoemAlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.dates_delete_title)) },
            text = {
                Text(
                    stringResource(R.string.dates_delete_warning, idea.details.title),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                VdvoemTextButton(onClick = {
                    removing = null
                    onAction(DatesAction.Delete(idea))
                }, enabled = state.canWrite) { Text(stringResource(R.string.dates_delete)) }
            },
            dismissButton = {
                VdvoemTextButton(onClick = { removing = null }) { Text(stringResource(R.string.dates_cancel)) }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DateFilterPanel(filters: DateFilters, onChange: (DateFilters) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            DateSource.entries.forEach { source ->
                val label = when (source) {
                    DateSource.ALL -> R.string.dates_budget_all
                    DateSource.OURS -> R.string.dates_ours
                    DateSource.BUILT_IN -> R.string.dates_collection
                }
                DateChip(stringResource(label), filters.source == source) { onChange(filters.copy(source = source)) }
            }
            DateChip(stringResource(R.string.dates_favorites), filters.favoritesOnly) {
                onChange(filters.copy(favoritesOnly = !filters.favoritesOnly))
            }
        }
        Text(stringResource(R.string.dates_budget), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            DateChip(stringResource(R.string.dates_budget_all), filters.budget == null) { onChange(filters.copy(budget = null)) }
            Budget.entries.forEach { budget ->
                DateChip(stringResource(budget.labelRes), filters.budget == budget) { onChange(filters.copy(budget = budget)) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            VdvoemTextButton(onClick = { expanded = !expanded }) {
                val summary = listOfNotNull(
                    filters.category?.let { stringResource(it.label) },
                    filters.atHome?.let { stringResource(if (it) R.string.dates_home else R.string.dates_out) }
                ).joinToString(" · ")
                Text(when {
                    expanded -> stringResource(R.string.dates_hide_filters)
                    summary.isNotEmpty() -> summary
                    else -> stringResource(R.string.dates_more_filters)
                })
            }
            if (filters != DateFilters()) {
                VdvoemTextButton(onClick = { onChange(DateFilters()) }) { Text(stringResource(R.string.dates_reset)) }
            }
        }
        if (expanded) {
            DateOptions(filters.category, filters.atHome, allowAny = true,
                onCategory = { onChange(filters.copy(category = it)) },
                onHome = { onChange(filters.copy(atHome = it)) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DateOptions(
    category: DateCategory?, atHome: Boolean?, allowAny: Boolean,
    onCategory: (DateCategory?) -> Unit, onHome: (Boolean?) -> Unit
) {
    Text(stringResource(R.string.dates_category), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        if (allowAny) DateChip(stringResource(R.string.dates_budget_all), category == null) { onCategory(null) }
        DateCategory.entries.forEach { value ->
            DateChip(stringResource(value.label), category == value) { onCategory(value) }
        }
    }
    Text(stringResource(R.string.dates_where), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        if (allowAny) DateChip(stringResource(R.string.dates_anywhere), atHome == null) { onHome(null) }
        DateChip(stringResource(R.string.dates_home), atHome == true) { onHome(true) }
        DateChip(stringResource(R.string.dates_out), atHome == false) { onHome(false) }
    }
}

@Composable
private fun DateChip(label: String, selected: Boolean, onClick: () -> Unit) {
    VdvoemFilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        modifier = Modifier.heightIn(min = VdvoemSizes.touchTarget.coerceAtLeast(VdvoemSizes.minimumTouchTarget))
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DateCard(
    idea: DateOption, state: DatesUiState, onAction: (DatesAction) -> Unit,
    onRemove: (SharedDate) -> Unit, highlighted: Boolean = false
) {
    val title = when (idea) {
        is DateIdea -> stringResource(idea.titleRes)
        is SharedDate -> idea.details.title
    }
    val description = when (idea) {
        is DateIdea -> stringResource(idea.textRes)
        is SharedDate -> idea.details.description
    }
    val favorite = idea.id in state.favorites
    val scheme = MaterialTheme.colorScheme
    VdvoemCard(containerColor = if (highlighted) scheme.primaryContainer else scheme.surfaceContainerLow) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            if (idea is DateIdea) {
                Text(idea.emoji, style = MaterialTheme.typography.titleLarge, modifier = Modifier.clearAndSetSemantics { })
            }
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics {
                heading()
                if (highlighted) liveRegion = LiveRegionMode.Polite
            })
            VdvoemFilledTonalIconButton(onClick = { onAction(DatesAction.Favorite(idea)) }, enabled = state.canWrite) {
                Icon(
                    if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    stringResource(if (favorite) R.string.dates_unfavorite else R.string.dates_favorite, title)
                )
            }
        }
        if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodyMedium)
        FlowRow(
            modifier = Modifier.padding(top = VdvoemSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
        ) {
            val cost = (idea as? SharedDate)?.details?.costRub
            InfoPill(if (cost != null) stringResource(R.string.dates_cost_value, cost) else stringResource(idea.budget.labelRes))
            InfoPill(stringResource(idea.category.label))
            if (idea is SharedDate) {
                InfoPill(stringResource(if (idea.mine) R.string.dates_by_me else R.string.dates_by_partner))
            }
        }
        if (idea is SharedDate) {
            var expanded by rememberSaveable(idea.id) { mutableStateOf(false) }
            VdvoemTextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.dates_less else R.string.dates_details))
            }
            if (expanded) {
                val detail = idea.details
                Text(listOfNotNull(
                    stringResource(if (idea.atHome) R.string.dates_home else R.string.dates_out),
                    detail.place.takeIf { it.isNotEmpty() },
                    detail.durationMinutes?.let { stringResource(R.string.dates_duration_value, it) }
                ).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                if (detail.note.isNotEmpty()) {
                    Text(stringResource(R.string.dates_note_value, detail.note), style = MaterialTheme.typography.bodyMedium)
                }
                if (detail.link.isNotEmpty()) {
                    val actions = rememberPlatformActions()
                    VdvoemTextButton(onClick = { actions.openUrl(detail.link) }) { Text(detail.link) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                    VdvoemOutlinedButton(onClick = { onAction(DatesAction.Edit(idea)) }, enabled = state.canWrite) {
                        Text(stringResource(R.string.dates_edit))
                    }
                    VdvoemTextButton(onClick = { onRemove(idea) }, enabled = state.canWrite) {
                        Text(stringResource(R.string.dates_delete))
                    }
                }
            }
        }
    }
}

@Preview(name = "Свидания", showBackground = true)
@Preview(name = "Свидания — горизонтально", showBackground = true, widthDp = 740, heightDp = 360, locale = "ru")
@Composable
private fun DatesScreenPreview() {
    VdvoemTheme(darkTheme = false) {
        DatesScreen(DatesUiState(collection = DateCollection(PreferenceAccess("me"), emptyList(), emptyMap()), pickedId = "picnic"), {})
    }
}

@Preview(name = "Общая идея", showBackground = true, locale = "en")
@Composable
private fun SharedDatePreview() {
    val details = DateDetails(
        stringResource(R.string.dates_idea_pottery_title), stringResource(R.string.dates_idea_pottery_text),
        costRub = 2800, category = DateCategory.CREATIVE
    )
    val date = SharedDate("id", details, false, 1)
    VdvoemTheme(darkTheme = true) {
        val collection = DateCollection(PreferenceAccess("me"), listOf(date), mapOf(date.id to "mark"))
        DateCard(date, DatesUiState(collection), {}, {})
    }
}
