@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.vdvoem.feature.timetable.packing

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.components.*
import app.vdvoem.core.ui.platform.PlatformBackHandler
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.timetable.resources.*
import app.vdvoem.feature.timetable.resources.Res as R
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

internal fun Responsibility.label() = when (this) {
    Responsibility.OWNER -> R.string.pack_me
    Responsibility.OTHER -> R.string.pack_partner
    Responsibility.BOTH -> R.string.pack_both
    Responsibility.NONE -> R.string.pack_none
}

internal fun Lesson.caption() = "${Lesson.formatMinute(startMinute)} · $subject"

@Composable
internal fun PackingSummary(state: PackingState, tomorrow: LocalDate, open: () -> Unit) {
    val list = state.feed?.on(tomorrow)
    VdvoemCard(Modifier.padding(horizontal = VdvoemSpacing.screenHorizontal), onClick = open) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            Icon(Icons.Default.Backpack, null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.pack_tomorrow), style = MaterialTheme.typography.titleMedium)
                val caption = when {
                    state.error == PackingError.READ -> stringResource(R.string.pack_read)
                    list == null -> stringResource(R.string.pack_loading)
                    list.isEmpty() -> stringResource(R.string.pack_start)
                    else -> stringResource(R.string.pack_progress, list.count { it.ready }, list.size)
                }
                Text(caption, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
        list?.filterNot { it.ready }?.take(2)?.forEach { item ->
            Text(stringResource(R.string.pack_line, item.details.title, stringResource(item.details.assignment.label())),
                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun PackingScreen(
    vm: PackingViewModel, state: PackingState, tomorrow: LocalDate, lessons: List<Lesson>, modifier: Modifier, back: () -> Unit
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val date = state.selected ?: tomorrow
    val feed = state.feed
    val list = feed?.on(date).orEmpty()
    val day = lessons.filter { it.weekday == date.dayOfWeek.isoDayNumber }.sortedBy { it.startMinute }
    val add = { vm.edit(PackingDetails("", date, Responsibility.NONE), null) }
    PlatformBackHandler(enabled = !picking && state.draft == null, onBack = back)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(
        start = VdvoemSpacing.screenHorizontal, end = VdvoemSpacing.screenHorizontal, bottom = VdvoemSpacing.listBottom
    ), verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        item {
            VdvoemTextButton(onClick = back) { Text(stringResource(R.string.pack_back)) }
            Text(stringResource(if (date == tomorrow) R.string.pack_tomorrow else R.string.pack_heading),
                Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                VdvoemTextButton(onClick = { picking = true }) {
                    Icon(Icons.Default.DateRange, null)
                    Text(Dates.format(date), Modifier.padding(start = VdvoemSpacing.sm))
                }
                if (state.selected != null) VdvoemTextButton(onClick = { vm.select(null) }) {
                    Text(stringResource(R.string.pack_reset))
                }
            }
            if (feed != null) Text(stringResource(if (feed.access.connected) R.string.pack_offline else R.string.pack_local),
                style = MaterialTheme.typography.bodySmall)
        }
        if (state.error != null && state.draft == null) item {
            PackingFailure(state.error)
            VdvoemTextButton(onClick = vm::retry) { Text(stringResource(R.string.pack_reload)) }
        }
        when {
            feed == null -> if (state.error == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            list.isEmpty() -> item {
                EmptyState(Icons.Default.Backpack, stringResource(R.string.pack_empty), stringResource(R.string.pack_hint),
                    actionLabel = stringResource(R.string.pack_add), onAction = add)
            }
            else -> {
                item {
                    val done = list.count { it.ready }
                    Text(stringResource(R.string.pack_progress, done, list.size), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    LinearProgressIndicator(progress = { done.toFloat() / list.size }, modifier = Modifier.fillMaxWidth())
                    VdvoemButton(onClick = add, enabled = !state.saving, modifier = Modifier.padding(top = VdvoemSpacing.sm)) {
                        Text(stringResource(R.string.pack_add))
                    }
                }
                items(list, key = { it.revision.id }) { item ->
                    PackingRow(item, day.find { it.id == item.details.lessonId }, !state.saving,
                        { vm.edit(item.details, item.revision) }, { vm.mark(item) })
                }
            }
        }
    }
    if (picking) PackingDate(date, { picking = false }) {
        vm.select(it)
        picking = false
    }
    state.draft?.let { draft ->
        PackingEditor(draft, lessons, feed?.previous.orEmpty(), state.saving, state.error,
            { vm.edit(it) }, { vm.edit(null) }, vm::save, vm::delete)
    }
}

@Composable
private fun PackingRow(item: PackingItem, lesson: Lesson?, enabled: Boolean, edit: () -> Unit, mark: () -> Unit) {
    val data = item.details
    VdvoemCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(data.title, style = MaterialTheme.typography.titleMedium)
                if (data.lessonId != null) Text(lesson?.caption() ?: stringResource(R.string.pack_lost),
                    style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(onClick = edit, enabled = enabled) {
                Icon(Icons.Default.Edit, stringResource(R.string.pack_edit_named, data.title))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            InfoPill(stringResource(R.string.pack_whose, stringResource(data.assignment.label())))
            if (item.ready) InfoPill(stringResource(R.string.pack_ready), icon = Icons.Default.Check)
        }
        val label = stringResource(R.string.pack_mark_named, data.title)
        Row(Modifier.fillMaxWidth().heightIn(min = VdvoemSizes.touchTarget)
            .toggleable(item.mine, enabled, Role.Checkbox) { mark() }
            .semantics { contentDescription = label }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            VdvoemCheckbox(checked = item.mine, onCheckedChange = null, enabled = enabled)
            Text(stringResource(R.string.pack_mark))
        }
        Text(stringResource(if (item.partner) R.string.pack_yes else R.string.pack_no),
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun PackingFailure(error: PackingError) {
    Text(stringResource(when (error) {
        PackingError.READ -> R.string.pack_read
        PackingError.WRITE -> R.string.pack_write
        PackingError.CHANGED -> R.string.pack_changed
        PackingError.REMOVED -> R.string.pack_removed
    }), Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
}

@Preview(showBackground = true)
@Composable
private fun PackingPreview() {
    val date = LocalDate(2027, 5, 4)
    val item = PackingItem(PackingRevision("a", 2, 10, "me"),
        PackingDetails(stringResource(R.string.pack_book), date, Responsibility.BOTH), "mark", true, false)
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
        VdvoemTheme(darkTheme = true) {
            Column {
                PackingSummary(PackingState(PackingFeed(PreferenceAccess("me"), listOf(item))), date) {}
                PackingRow(item, null, true, {}, {})
            }
        }
    }
}
