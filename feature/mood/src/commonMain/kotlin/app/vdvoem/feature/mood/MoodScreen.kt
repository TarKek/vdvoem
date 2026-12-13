package app.vdvoem.feature.mood

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.SentimentSatisfiedAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.minusDays
import app.vdvoem.core.ui.components.EmptyState
import app.vdvoem.core.ui.components.InfoPill
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemTextButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.mood.resources.*
import app.vdvoem.feature.mood.resources.Res as R
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@Composable
internal fun MoodScreen(
    state: MoodState,
    onMark: (MoodSession, Mood) -> Unit,
    onEdit: (PreferenceAccess, MoodEntry, Mood, String) -> Unit,
    onDelete: (PreferenceAccess, MoodEntry) -> Unit,
    onRetry: () -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier
) {
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    val session = state.session
    if (session == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (state.loadingFailed) {
                EmptyState(
                    Icons.Filled.SentimentSatisfiedAlt, stringResource(R.string.mood_load_error),
                    stringResource(R.string.mood_module_description), modifier = Modifier.verticalScroll(rememberScrollState()),
                    actionLabel = stringResource(R.string.mood_retry),
                    onAction = onRetry
                )
            } else LinearProgressIndicator()
        }
        return
    }
    val access = session.access
    val today = session.today
    fun MoodEntry.editorKey() = "${access.ownerDeviceId}/${access.pairId}/$id/$version"
    val entry = editor?.let { key ->
        today.own?.takeIf { it.editorKey() == key } ?: session.history.firstNotNullOfOrNull { day ->
            day.own?.takeIf { it.editorKey() == key }
        }
    }
    val openEditor: (MoodEntry) -> Unit = {
        onClearError()
        editor = it.editorKey()
    }
    val snackbar = remember { SnackbarHostState() }
    val error = stringResource(R.string.mood_write_error)
    LaunchedEffect(state.writeFailed, entry) {
        if (state.writeFailed && entry == null) {
            snackbar.showSnackbar(error)
            onClearError()
        }
    }

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = VdvoemSpacing.screenHorizontal, end = VdvoemSpacing.screenHorizontal,
                top = VdvoemSpacing.sm, bottom = VdvoemSpacing.listBottom
            ),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
        ) {
            item(key = "today") {
                VdvoemCard {
                    Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)) {
                        SectionHeader(stringResource(R.string.mood_today))
                        TodayMood(session, state.saving, onMark, compact = false)
                        if (today.own != null) {
                            VdvoemTextButton(onClick = { openEditor(today.own) }, enabled = !state.saving) {
                                Icon(Icons.Filled.Edit, null, Modifier.size(VdvoemSizes.iconMd))
                                Text(stringResource(R.string.mood_details), Modifier.padding(start = VdvoemSpacing.sm))
                            }
                        }
                    }
                }
            }
            today.partner?.let { partner ->
                item(key = "partner") {
                    VdvoemCard(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                        MoodSummary(partner, access.connected)
                    }
                }
            }
            item(key = "history") { SectionHeader(stringResource(R.string.mood_history)) }
            if (session.history.isEmpty()) {
                item { Text(stringResource(R.string.mood_history_empty), style = MaterialTheme.typography.bodyMedium) }
            }
            items(session.history, key = { it.date.toString() }) { day ->
                VdvoemCard {
                    Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                        val date = Dates.format(day.date)
                        SectionHeader(date) {
                            day.own?.let { own ->
                                IconButton(onClick = { openEditor(own) }, enabled = !state.saving) {
                                    Icon(Icons.Filled.Edit, stringResource(R.string.mood_edit, date))
                                }
                            }
                        }
                        day.own?.let { MoodSummary(it, access.connected) }
                        day.partner?.let { MoodSummary(it, access.connected) }
                    }
                }
            }
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }
    // Только подтверждённая запись с новой версией закрывает редактор. Ошибка оставляет черновик.
    if (entry != null) {
        MoodEditor(
            entry, access.connected, state.saving, state.writeFailed,
            onSave = { mood, comment -> onEdit(access, entry, mood, comment) },
            onDelete = { onDelete(access, entry) },
            onDismiss = {
                onClearError()
                editor = null
            }
        )
    } else if (editor != null) {
        LaunchedEffect(editor) { editor = null }
    }
}

internal fun moodVisibilityHint(entry: MoodEntry?, connected: Boolean) = when {
    entry?.shared == false -> if (connected) R.string.mood_legacy_hint else R.string.mood_legacy_future_hint
    !connected -> R.string.mood_future_hint
    else -> R.string.mood_share_hint
}

@Composable
private fun TodayMood(session: MoodSession, saving: Boolean, onMark: (MoodSession, Mood) -> Unit, compact: Boolean) {
    val own = session.today.own
    val connected = session.access.connected
    if (own == null || !own.shared) {
        Text(stringResource(moodVisibilityHint(own, connected)), style = MaterialTheme.typography.bodyMedium)
    }
    if (own?.shared != false) {
        MoodPicker(own?.mood, !saving) { onMark(session, it) }
    }
    if (own != null) MoodSummary(own, connected, compact)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoodSummary(entry: MoodEntry, connected: Boolean, compact: Boolean = false) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.align(Alignment.CenterVertically)) {
            Icon(entry.mood.icon, null, Modifier.size(VdvoemSizes.iconLg))
            Text(
                stringResource(if (entry.mine) R.string.mood_own else R.string.mood_partner, stringResource(entry.mood.label)),
                Modifier.padding(start = VdvoemSpacing.sm), style = MaterialTheme.typography.titleSmall
            )
        }
        if (entry.mine) {
            val label = when {
                !entry.shared -> R.string.mood_private
                !connected -> R.string.mood_queued
                else -> R.string.mood_shared
            }
            InfoPill(stringResource(label), icon = if (entry.shared) Icons.Filled.People else Icons.Filled.Lock)
        }
    }
    if (entry.comment.isNotBlank() && (!compact || entry.shared)) {
        Text(entry.comment, style = MaterialTheme.typography.bodyMedium,
            maxLines = if (compact) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun MoodHomeContent(
    state: MoodState,
    onMark: (MoodSession, Mood) -> Unit,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    VdvoemCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = VdvoemSizes.minimumTouchTarget).clickable(
                    onClick = onOpen, role = Role.Button, onClickLabel = stringResource(R.string.mood_open)
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.mood_module_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(Icons.Filled.ChevronRight, null)
            }
            val session = state.session
            when {
                state.loadingFailed -> {
                    Text(stringResource(R.string.mood_load_error))
                    VdvoemTextButton(onClick = onRetry) { Text(stringResource(R.string.mood_retry)) }
                }
                session == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> {
                    TodayMood(session, state.saving, onMark, compact = true)
                    if (session.today.own?.shared == false) {
                        VdvoemTextButton(onClick = onOpen) { Text(stringResource(R.string.mood_open)) }
                    }
                    session.today.partner?.let { MoodSummary(it, session.access.connected, compact = true) }
                    if (state.writeFailed) {
                        Text(stringResource(R.string.mood_write_error), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                }
            }
        }
    }
}

private fun previewState(): MoodState {
    val date = Dates.today()
    val own = MoodEntry("own", date, Mood.GOOD, "Получилось выспаться", true, true, 1)
    val partner = MoodEntry("partner", date, Mood.GREAT, "Вечером идём гулять?", true, false, 1)
    val past = date.minusDays(1)
    return MoodState(MoodSession(
        PreferenceAccess("me", "pair", true), MoodDay(date, own, partner),
        listOf(MoodDay(past, own.copy(id = "previous", date = past, mood = Mood.NEUTRAL, comment = "", shared = false), null))
    ))
}

@Preview
@Composable
private fun MoodScreenPreview() {
    VdvoemTheme(darkTheme = false) { MoodScreen(previewState(), { _, _ -> }, { _, _, _, _ -> }, { _, _ -> }, {}, {}) }
}

@Preview
@Composable
private fun MoodHomePreview() {
    VdvoemTheme(darkTheme = true) { MoodHomeContent(previewState(), { _, _ -> }, {}, {}) }
}
