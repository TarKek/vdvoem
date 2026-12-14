@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.vdvoem.feature.timetable.packing

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.components.*
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.timetable.resources.*
import app.vdvoem.feature.timetable.resources.Res as R
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PackingDate(date: LocalDate, cancel: () -> Unit, select: (LocalDate) -> Unit) {
    val picker = rememberDatePickerState(initialSelectedDateMillis = Dates.startOfDay(date), yearRange = 1900..2100,
        initialDisplayMode = if (LocalDensity.current.fontScale > 1.3f) DisplayMode.Input else DisplayMode.Picker)
    VdvoemDatePickerDialog(onDismissRequest = cancel, modifier = Modifier.imePadding(),
        dismissButton = { VdvoemTextButton(onClick = cancel) { Text(stringResource(R.string.pack_cancel)) } },
        confirmButton = {
            VdvoemTextButton(enabled = picker.selectedDateMillis != null, onClick = {
                picker.selectedDateMillis?.let { select(Dates.toLocalDate(it)) }
            }) { Text(stringResource(R.string.pack_choose)) }
        }) { DatePicker(state = picker) }
}

@Composable
private fun TitleChoices(previous: List<String>, select: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val standard = listOf(R.string.pack_book, R.string.pack_notebook, R.string.pack_charger, R.string.pack_uniform,
        R.string.pack_laptop, R.string.pack_calculator, R.string.pack_stationery, R.string.pack_materials)
        .map { stringResource(it) }
    Box {
        VdvoemTextButton(onClick = { menu = true }) { Text(stringResource(R.string.pack_suggestions)) }
        VdvoemDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            val recent = previous.filterNot { title -> standard.any { title.equals(it, ignoreCase = true) } }
            if (recent.isNotEmpty()) Text(stringResource(R.string.pack_previous),
                Modifier.padding(horizontal = VdvoemSpacing.lg), style = MaterialTheme.typography.labelLarge)
            recent.forEach { title ->
                DropdownMenuItem(text = { Text(title) }, onClick = { select(title); menu = false })
            }
            if (recent.isNotEmpty()) HorizontalDivider()
            standard.forEach { title ->
                DropdownMenuItem(text = { Text(title) }, onClick = { select(title); menu = false })
            }
        }
    }
}

@Composable
internal fun PackingEditor(
    draft: PackingDraft, lessons: List<Lesson>, previous: List<String>, saving: Boolean, error: PackingError?,
    update: (PackingDetails) -> Unit, dismiss: () -> Unit, save: () -> Unit, delete: () -> Unit
) {
    val data = draft.details
    var deleting by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val day = lessons.filter { it.weekday == data.date.dayOfWeek.isoDayNumber }.sortedBy { it.startMinute }
    VdvoemAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(if (draft.revision == null) R.string.pack_add else R.string.pack_edit)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                OutlinedTextField(value = data.title, onValueChange = { update(data.copy(title = it)) },
                    label = { Text(stringResource(R.string.pack_name)) }, singleLine = true,
                    enabled = !saving, modifier = Modifier.fillMaxWidth(), isError = data.title.length > TITLE_LIMIT,
                    supportingText = {
                        if (data.title.length > TITLE_LIMIT) Text(stringResource(R.string.pack_limit, TITLE_LIMIT))
                    })
                TitleChoices(previous) { update(data.copy(title = it)) }
                Text(stringResource(R.string.pack_assign), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                    Responsibility.entries.forEach { role ->
                        VdvoemFilterChip(selected = role == data.assignment,
                            onClick = { update(data.copy(assignment = role)) }, label = { Text(stringResource(role.label())) })
                    }
                }
                Text(stringResource(R.string.pack_perspective), style = MaterialTheme.typography.bodySmall)
                VdvoemTextButton(onClick = { picking = true }, enabled = !saving) {
                    Text(stringResource(R.string.pack_date, Dates.format(data.date)))
                }
                if (day.isNotEmpty() || data.lessonId != null) {
                    Text(stringResource(R.string.pack_lesson), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                        VdvoemFilterChip(selected = data.lessonId == null,
                            onClick = { update(data.copy(lessonId = null)) }, label = { Text(stringResource(R.string.pack_free)) })
                        day.forEach { lesson ->
                            VdvoemFilterChip(selected = data.lessonId == lesson.id,
                                onClick = { update(data.copy(lessonId = lesson.id)) }, label = { Text(lesson.caption()) })
                        }
                    }
                    if (data.lessonId != null) {
                        val lesson = day.find { it.id == data.lessonId }
                        if (lesson == null) Text(stringResource(R.string.pack_lost))
                        else if (lesson.textbookBy.isNotBlank()) Text(stringResource(R.string.timetable_textbook_taken, lesson.textbookBy))
                    }
                }
                if (draft.revision != null) VdvoemTextButton(enabled = !saving, onClick = { deleting = true }) {
                    Text(stringResource(R.string.pack_delete))
                }
                if (error != null) PackingFailure(error)
            }
        },
        dismissButton = { VdvoemTextButton(onClick = dismiss, enabled = !saving) { Text(stringResource(R.string.pack_cancel)) } },
        confirmButton = {
            VdvoemTextButton(onClick = save, enabled = !saving && data.valid) { Text(stringResource(R.string.pack_save)) }
        }
    )
    if (picking) PackingDate(data.date, { picking = false }) { date ->
        update(data.copy(date = date, lessonId = data.lessonId?.takeIf { date.dayOfWeek == data.date.dayOfWeek }))
        picking = false
    }
    if (deleting) VdvoemAlertDialog(onDismissRequest = { deleting = false },
        text = { Text(stringResource(R.string.pack_confirm), Modifier.verticalScroll(rememberScrollState())) },
        dismissButton = { VdvoemTextButton(onClick = { deleting = false }) { Text(stringResource(R.string.pack_cancel)) } },
        confirmButton = {
            VdvoemTextButton(onClick = { deleting = false; delete() }) { Text(stringResource(R.string.pack_delete)) }
        })
}

@Preview(showBackground = true)
@Composable
private fun PackingEditorPreview() = VdvoemTheme {
    PackingEditor(PackingDraft(PackingDetails("", LocalDate(2027, 5, 4), Responsibility.NONE), null, "me", ""),
        emptyList(), emptyList(), false, null, {}, {}, {}, {})
}
