package app.vdvoem.feature.cycle

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DisplayMode
import app.vdvoem.core.ui.components.VdvoemDatePickerDialog as DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.vdvoem.core.ui.components.VdvoemModalBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.StringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import org.jetbrains.compose.ui.tooling.preview.Preview
import app.vdvoem.core.domain.cycle.CycleEstimateSource
import app.vdvoem.core.domain.model.Flow
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.minusDays
import app.vdvoem.core.ui.components.EmptyState
import app.vdvoem.core.ui.components.InfoPill
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemAlertDialog as AlertDialog
import app.vdvoem.core.ui.components.VdvoemFilterChip as FilterChip
import app.vdvoem.core.ui.components.VdvoemOutlinedButton as OutlinedButton
import app.vdvoem.core.ui.components.VdvoemTextButton as TextButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.core.ui.theme.VdvoemTheme
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import app.vdvoem.core.domain.time.*
import app.vdvoem.feature.cycle.resources.*
import app.vdvoem.feature.cycle.resources.Res as R

/** Стабильные ключи симптомов — совпадают с доменной моделью. */
private val symptomKeys = listOf(
    "cramps", "headache", "backache", "acne", "bloating",
    "fatigue", "nausea", "breasts", "sleep"
)

/** Стабильные ключи настроения. */
private val moodKeys = listOf("happy", "calm", "sad", "irritable", "anxious", "energetic")

/**
 * Трекер цикла: явные записи менструаций, календарь, симптомы и оценка по записям.
 *
 * Дневные симптомы и настройки общие для пары; новые даты менструаций хранятся локально.
 */
@Composable
fun CycleScreen(
    state: CycleUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onOpenPeriodSheet: () -> Unit,
    onOpenSymptoms: () -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    onStartPeriodToday: () -> Unit,
    onEndPeriodToday: () -> Unit,
    onStartPeriodAt: (Long) -> Unit,
    onDismissSheet: () -> Unit,
    onUpdateDraft: ((CycleDayDraft) -> CycleDayDraft) -> Unit,
    onSaveDraft: () -> Unit,
    onClearDay: () -> Unit,
    onAddPeriod: () -> Unit,
    onEditPeriod: (String) -> Unit,
    onUpdatePeriodDraft: ((CyclePeriodDraft) -> CyclePeriodDraft) -> Unit,
    onSavePeriod: () -> Unit,
    onDeletePeriod: () -> Unit,
    onOpenSettings: () -> Unit,
    onUpdateSettings: ((CycleSettingsDraft) -> CycleSettingsDraft) -> Unit,
    onSaveSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = VdvoemSpacing.screenHorizontal,
            end = VdvoemSpacing.screenHorizontal,
            top = VdvoemSpacing.sm,
            bottom = VdvoemSpacing.listBottom
        ),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        if (state.isEmpty) {
            item(key = "empty") {
                EmptyState(
                    icon = Icons.Filled.Favorite,
                    title = stringResource(R.string.cycle_empty_title),
                    message = stringResource(R.string.cycle_empty_message),
                    actionLabel = stringResource(R.string.cycle_empty_action),
                    onAction = onAddPeriod
                )
            }
        } else {
            item(key = "hero") { CycleHeroCard(hero = state.hero) }
        }

        item(key = "actions") {
            CycleActions(
                onPeriod = onOpenPeriodSheet,
                onSymptoms = onOpenSymptoms,
                onNote = { onOpenDay(state.today) },
                onSettings = onOpenSettings
            )
        }

        if (state.sheet == null && state.error != null) {
            item(key = "save-error") {
                Text(
                    text = stringResource(state.error),
                    style = MaterialTheme.typography.bodySmall,
                    color = adaptiveContentColor(MaterialTheme.colorScheme.error)
                )
            }
        }

        item(key = "calendar") {
            CycleCalendarCard(
                month = state.month,
                weekOffset = state.weekOffset,
                marks = state.marks,
                onPreviousMonth = onPreviousMonth,
                onNextMonth = onNextMonth,
                onDayClick = onOpenDay
            )
        }

        item(key = "periods-title") {
            SectionHeader(
                title = stringResource(R.string.cycle_periods_title),
                trailing = {
                    TextButton(onClick = onAddPeriod) {
                        Text(stringResource(R.string.cycle_period_add))
                    }
                }
            )
        }
        if (state.periods.isEmpty()) {
            item(key = "periods-empty") {
                Text(
                    text = stringResource(R.string.cycle_periods_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(state.periods, key = { "period-${it.id}" }) { period ->
            CyclePeriodCard(
                start = period.start,
                endInclusive = period.endInclusive,
                onClick = { onEditPeriod(period.id) }
            )
        }

        if (!state.isEmpty) {
            item(key = "history") {
                CycleHistoryCard(history = state.history, currentDay = state.hero.cycleDay)
            }
            item(key = "chart") {
                CycleChartCard(chart = state.chart)
            }
        }
    }

    when (val sheet = state.sheet) {
        is CycleSheet.Period -> PeriodSheet(
            onDismiss = onDismissSheet,
            onStartToday = onStartPeriodToday,
            onEndToday = onEndPeriodToday,
            onStartAt = onStartPeriodAt,
            error = state.error
        )

        is CycleSheet.Day -> {
            val period = state.periods.firstOrNull { period ->
                sheet.draft.date >= period.start &&
                    sheet.draft.date <= (period.endInclusive ?: period.start)
            } ?: state.periods.filter { period ->
                state.marks[sheet.draft.date]?.period == true &&
                    period.endInclusive == null && period.start <= sheet.draft.date
            }.maxByOrNull { it.start }
            DaySheet(
                draft = sheet.draft,
                isToday = sheet.draft.date == state.today,
                onDismiss = onDismissSheet,
                onUpdate = onUpdateDraft,
                onSave = onSaveDraft,
                onClear = onClearDay,
                hasPeriod = period != null,
                onPeriod = {
                    if (period != null) onEditPeriod(period.id)
                    else onStartPeriodAt(Dates.startOfDay(sheet.draft.date))
                },
                error = state.error
            )
        }

        is CycleSheet.PeriodEdit -> CyclePeriodEditor(
            draft = sheet.draft,
            today = state.today,
            canDelete = state.periods.any { it.id == sheet.draft.id },
            error = state.error,
            onDismiss = onDismissSheet,
            onUpdate = onUpdatePeriodDraft,
            onSave = onSavePeriod,
            onDelete = onDeletePeriod
        )

        is CycleSheet.Settings -> CycleSettingsEditor(
            draft = sheet.draft,
            error = state.error,
            onDismiss = onDismissSheet,
            onUpdate = onUpdateSettings,
            onSave = onSaveSettings
        )

        null -> Unit
    }
}

@Composable
private fun CycleHeroCard(hero: CycleHero, modifier: Modifier = Modifier) {
    VdvoemCard(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.primaryContainer
    ) {
        Text(
            text = heroTitle(hero),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Spacer(Modifier.height(VdvoemSpacing.sm))
        Text(
            text = stringResource(R.string.cycle_current_cycle, hero.cycleDay),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            text = heroSubtitle(hero),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Spacer(Modifier.height(VdvoemSpacing.sm))
        Text(
            text = stringResource(R.string.cycle_estimate_approximate),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            text = estimateSourceLabel(hero.estimateSource),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        val durationSource = when (hero.periodEstimateSource) {
            CycleEstimateSource.HISTORY -> R.string.cycle_period_estimate_history
            CycleEstimateSource.HISTORY_PRELIMINARY -> R.string.cycle_period_estimate_preliminary
            CycleEstimateSource.SETTINGS -> R.string.cycle_period_estimate_settings
            CycleEstimateSource.NONE -> null
        }
        Text(
            text = if (hero.periodLength > 0 && durationSource != null) {
                pluralStringResource(
                    R.plurals.cycle_period_duration_estimate, hero.periodLength,
                    hero.periodLength, stringResource(durationSource)
                )
            } else stringResource(R.string.cycle_period_estimate_unknown),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        if (hero.irregular) {
            Spacer(Modifier.height(VdvoemSpacing.sm))
            Text(
                text = stringResource(R.string.cycle_estimate_variable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        hero.ovulationDate?.let { date ->
            Spacer(Modifier.height(VdvoemSpacing.sm))
            Text(
                text = stringResource(R.string.cycle_ovulation_on, Dates.format(date)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                text = stringResource(R.string.cycle_estimate_not_contraception),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CycleActions(
    onPeriod: () -> Unit,
    onSymptoms: () -> Unit,
    onNote: () -> Unit,
    onSettings: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        OutlinedButton(onClick = onPeriod, modifier = Modifier.fillMaxWidth()) {
            Icon(
                imageVector = Icons.Filled.DateRange,
                contentDescription = null,
                modifier = Modifier.size(VdvoemSizes.iconMd)
            )
            Spacer(Modifier.width(VdvoemSpacing.sm))
            Text(stringResource(R.string.cycle_action_period))
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val minActionWidth = VdvoemSizes.touchTarget * 2 + VdvoemSpacing.xxl
            val columns = if (
                maxWidth / LocalDensity.current.fontScale >= minActionWidth * 2 + VdvoemSpacing.sm
            ) 2 else 1
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                maxItemsInEachRow = columns
            ) {
                OutlinedButton(
                    onClick = onSymptoms,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = null,
                        modifier = Modifier.size(VdvoemSizes.iconMd)
                    )
                    Spacer(Modifier.width(VdvoemSpacing.xs))
                    Text(stringResource(R.string.cycle_action_symptoms))
                }
                OutlinedButton(
                    onClick = onNote,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(VdvoemSizes.iconMd)
                    )
                    Spacer(Modifier.width(VdvoemSpacing.xs))
                    Text(stringResource(R.string.cycle_action_note))
                }
            }
        }
        TextButton(onClick = onSettings, modifier = Modifier.fillMaxWidth()) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = null,
                modifier = Modifier.size(VdvoemSizes.iconMd)
            )
            Spacer(Modifier.width(VdvoemSpacing.sm))
            Text(stringResource(R.string.cycle_settings_title))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CycleCalendarCard(
    month: CycleMonth,
    weekOffset: Int,
    marks: Map<LocalDate, CycleDayMark>,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onDayClick: (LocalDate) -> Unit
) {
    VdvoemCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPreviousMonth) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.cycle_previous_month)
                )
            }
            Text(
                text = monthLabel(month),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onNextMonth) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.cycle_next_month)
                )
            }
        }
        CalendarWeekdayHeader()
        Spacer(Modifier.height(VdvoemSpacing.xs))
        val monthLength = month.lengthOfMonth()
        val rows = (weekOffset + monthLength + 6) / 7
        for (row in 0 until rows) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (column in 0 until 7) {
                    val dayOfMonth = row * 7 + column - weekOffset + 1
                    if (dayOfMonth in 1..monthLength) {
                        val date = month.atDay(dayOfMonth)
                        val mark = marks[date] ?: CycleDayMark(date = date)
                        Box(modifier = Modifier.weight(1f)) {
                            DayCell(mark = mark, onClick = { onDayClick(date) })
                        }
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        Spacer(Modifier.height(VdvoemSpacing.sm))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.md),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
        ) {
            LegendItem(
                color = MaterialTheme.colorScheme.primary,
                label = stringResource(R.string.cycle_legend_period),
                shape = CalendarLegendShape.Filled
            )
            LegendItem(
                color = MaterialTheme.colorScheme.primary,
                label = stringResource(R.string.cycle_legend_forecast),
                shape = CalendarLegendShape.Forecast
            )
            LegendItem(
                color = MaterialTheme.colorScheme.onSurface,
                label = stringResource(R.string.cycle_sheet_day_today),
                shape = CalendarLegendShape.Today
            )
            LegendItem(
                color = MaterialTheme.colorScheme.onSurface,
                label = stringResource(R.string.cycle_legend_selected),
                shape = CalendarLegendShape.Selected
            )
            if (marks.values.any { it.ovulation }) {
                LegendItem(
                    color = MaterialTheme.colorScheme.tertiary,
                    label = stringResource(R.string.cycle_legend_ovulation),
                    shape = CalendarLegendShape.Filled
                )
            }
        }
        Spacer(Modifier.height(VdvoemSpacing.sm))
        Text(
            text = stringResource(R.string.cycle_calendar_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CalendarWeekdayHeader() {
    val weekdays = stringArrayResource(R.array.cycle_weekdays)
    Row(modifier = Modifier.fillMaxWidth()) {
        weekdays.forEach { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun DayCell(mark: CycleDayMark, onClick: () -> Unit) {
    val density = LocalDensity.current
    val strokePx = with(density) { VdvoemSizes.borderThin.toPx() }
    val dashPx = with(density) { VdvoemSpacing.xs.toPx() }
    val forecastColor = MaterialTheme.colorScheme.primary
    val selectionColor = MaterialTheme.colorScheme.onSurface
    val container = when {
        mark.period -> MaterialTheme.colorScheme.primary
        mark.ovulation -> MaterialTheme.colorScheme.tertiary
        mark.fertile -> MaterialTheme.colorScheme.secondaryContainer
        else -> Color.Transparent
    }
    val content = when {
        mark.period -> MaterialTheme.colorScheme.onPrimary
        mark.ovulation -> MaterialTheme.colorScheme.onTertiary
        mark.fertile -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val dateDescription = Dates.format(mark.date)
    val dayState = listOfNotNull(
        if (mark.isToday) stringResource(R.string.cycle_sheet_day_today) else null,
        if (mark.isSelected) stringResource(R.string.cycle_legend_selected) else null,
        if (mark.period) stringResource(R.string.cycle_legend_period) else null,
        if (mark.forecast) stringResource(R.string.cycle_legend_forecast) else null,
        if (mark.ovulation) stringResource(R.string.cycle_legend_ovulation) else null,
        if (mark.fertile) stringResource(R.string.cycle_day_fertile) else null,
        if (mark.hasRecord) stringResource(R.string.cycle_day_has_record) else null
    ).joinToString(", ")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget))
            .then(
                if (mark.isSelected) {
                    Modifier.border(
                        VdvoemSizes.borderThin,
                        selectionColor,
                        MaterialTheme.shapes.extraSmall
                    )
                } else Modifier
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = dateDescription
                selected = mark.isSelected
                if (dayState.isNotEmpty()) stateDescription = dayState
            },
        contentAlignment = Alignment.Center
    ) {
        if (mark.forecast && !mark.period) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    color = forecastColor,
                    radius = (size.minDimension - strokePx) / 2f,
                    style = Stroke(
                        width = strokePx,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashPx, dashPx))
                    )
                )
            }
        }
        Box(
            modifier = Modifier
                .padding(vertical = VdvoemSpacing.sm)
                .sizeIn(minWidth = VdvoemSpacing.xxxl, minHeight = VdvoemSpacing.xxxl)
                .background(container, CircleShape)
                .then(
                    if (mark.isToday) {
                        Modifier.border(VdvoemSizes.borderThin, content, CircleShape)
                    } else {
                        Modifier
                    }
                )
                .padding(VdvoemSpacing.xxs),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = mark.date.dayOfMonth.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = content,
                fontWeight = if (mark.isToday) FontWeight.Bold else FontWeight.Normal,
                softWrap = false,
                modifier = Modifier.clearAndSetSemantics { }
            )
        }
        if (mark.hasRecord) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = VdvoemSpacing.xxs)
                    .size(VdvoemSpacing.xs)
                    .background(MaterialTheme.colorScheme.tertiary, CircleShape)
            )
        }
    }
}

private enum class CalendarLegendShape { Filled, Forecast, Today, Selected }

@Composable
private fun LegendItem(color: Color, label: String, shape: CalendarLegendShape) {
    val strokePx = with(LocalDensity.current) { VdvoemSizes.borderThin.toPx() }
    val dashPx = with(LocalDensity.current) { VdvoemSpacing.xxs.toPx() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
    ) {
        Canvas(modifier = Modifier.size(VdvoemSizes.iconSm)) {
            when (shape) {
                CalendarLegendShape.Filled -> drawCircle(color)
                CalendarLegendShape.Today -> drawCircle(
                    color = color,
                    radius = (size.minDimension - strokePx) / 2f,
                    style = Stroke(width = strokePx)
                )
                CalendarLegendShape.Forecast -> drawCircle(
                    color = color,
                    radius = (size.minDimension - strokePx) / 2f,
                    style = Stroke(
                        width = strokePx,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashPx, dashPx))
                    )
                )
                CalendarLegendShape.Selected -> drawRect(
                    color = color,
                    topLeft = Offset(strokePx / 2f, strokePx / 2f),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    style = Stroke(width = strokePx)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CycleHistoryCard(history: List<CycleHistoryItem>, currentDay: Int) {
    VdvoemCard {
        SectionHeader(title = stringResource(R.string.cycle_history_title))
        Spacer(Modifier.height(VdvoemSpacing.md))
        if (history.isEmpty()) {
            Text(
                text = stringResource(R.string.cycle_history_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            history.forEach { item ->
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = VdvoemSpacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs)
                ) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.cycle_history_length,
                            item.length,
                            item.length
                        ),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = stringResource(
                            R.string.cycle_history_range,
                            Dates.format(item.start),
                            Dates.format(item.end)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (currentDay > 0) {
            Spacer(Modifier.height(VdvoemSpacing.sm))
            HorizontalDivider(
                thickness = VdvoemSizes.borderThin,
                color = MaterialTheme.colorScheme.outlineVariant
            )
            Spacer(Modifier.height(VdvoemSpacing.sm))
            Text(
                text = stringResource(R.string.cycle_current_cycle, currentDay),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CycleChartCard(chart: CycleChart) {
    VdvoemCard {
        SectionHeader(title = stringResource(R.string.cycle_chart_title))
        Spacer(Modifier.height(VdvoemSpacing.md))
        if (chart.lengths.size < 2) {
            Text(
                text = stringResource(R.string.cycle_chart_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            CycleChartCanvas(lengths = chart.lengths, average = chart.average)
            Spacer(Modifier.height(VdvoemSpacing.lg))
            Row(modifier = Modifier.fillMaxWidth()) {
                ChartStat(
                    label = stringResource(R.string.cycle_chart_average),
                    value = chart.average,
                    modifier = Modifier.weight(1f)
                )
                ChartStat(
                    label = stringResource(R.string.cycle_chart_shortest),
                    value = chart.shortest,
                    modifier = Modifier.weight(1f)
                )
                ChartStat(
                    label = stringResource(R.string.cycle_chart_longest),
                    value = chart.longest,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ChartStat(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Простой график: столбики длины циклов и пунктир средней. Без сторонних библиотек. */
@Composable
private fun CycleChartCanvas(lengths: List<Int>, average: Int) {
    val barColor = MaterialTheme.colorScheme.primary
    val averageColor = MaterialTheme.colorScheme.tertiary
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val density = LocalDensity.current
    val strokePx = with(density) { VdvoemSizes.borderThin.toPx() }
    val radiusPx = with(density) { VdvoemSpacing.xs.toPx() }
    val dashPx = with(density) { VdvoemSpacing.xs.toPx() }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(VdvoemSpacing.huge * 2)
    ) {
        if (lengths.isEmpty()) return@Canvas
        val lowest = (lengths.min() - 1).coerceAtLeast(1)
        val highest = lengths.max() + 1
        val range = (highest - lowest).coerceAtLeast(1).toFloat()
        val topPadding = size.height * 0.1f
        val usable = size.height - topPadding

        fun yFor(value: Int): Float =
            size.height - usable * ((value - lowest).toFloat() / range)

        val slot = size.width / lengths.size
        val barWidth = slot * 0.55f
        lengths.forEachIndexed { index, value ->
            val top = yFor(value)
            drawRoundRect(
                color = barColor,
                topLeft = Offset(index * slot + (slot - barWidth) / 2f, top),
                size = Size(barWidth, (size.height - top).coerceAtLeast(strokePx)),
                cornerRadius = CornerRadius(radiusPx, radiusPx)
            )
        }
        drawLine(
            color = baselineColor,
            start = Offset(0f, size.height),
            end = Offset(size.width, size.height),
            strokeWidth = strokePx
        )
        if (average > 0) {
            val averageY = yFor(average)
            drawLine(
                color = averageColor,
                start = Offset(0f, averageY),
                end = Offset(size.width, averageY),
                strokeWidth = strokePx,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashPx * 2f, dashPx))
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodSheet(
    onDismiss: () -> Unit,
    onStartToday: () -> Unit,
    onEndToday: () -> Unit,
    onStartAt: (Long) -> Unit,
    error: StringResource? = null
) {
    var showPicker by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VdvoemSpacing.screenHorizontal)
                .padding(bottom = VdvoemSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
        ) {
            Text(
                text = stringResource(R.string.cycle_sheet_period_title),
                style = MaterialTheme.typography.titleLarge
            )
            OutlinedButton(onClick = onStartToday, modifier = Modifier.fillMaxWidth()) {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = null,
                    modifier = Modifier.size(VdvoemSizes.iconMd)
                )
                Spacer(Modifier.width(VdvoemSpacing.sm))
                Text(stringResource(R.string.cycle_sheet_period_started))
            }
            OutlinedButton(onClick = onEndToday, modifier = Modifier.fillMaxWidth()) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(VdvoemSizes.iconMd)
                )
                Spacer(Modifier.width(VdvoemSpacing.sm))
                Text(stringResource(R.string.cycle_sheet_period_ended))
            }
            OutlinedButton(
                onClick = { showPicker = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Filled.DateRange,
                    contentDescription = null,
                    modifier = Modifier.size(VdvoemSizes.iconMd)
                )
                Spacer(Modifier.width(VdvoemSpacing.sm))
                Text(stringResource(R.string.cycle_sheet_period_pick))
            }
            Text(
                text = stringResource(R.string.cycle_sheet_period_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            error?.let { message ->
                Text(
                    text = stringResource(message),
                    style = MaterialTheme.typography.bodySmall,
                    color = adaptiveContentColor(MaterialTheme.colorScheme.error)
                )
            }
        }
    }

    if (showPicker) {
        val windowSize = LocalWindowInfo.current.containerSize
        val useDateInput = windowSize.width > windowSize.height ||
            LocalDensity.current.fontScale > 1.3f
        val pickerState = rememberDatePickerState(
            initialDisplayMode = if (useDateInput) DisplayMode.Input else DisplayMode.Picker
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            showPicker = false
                            onStartAt(millis)
                        }
                    },
                    enabled = pickerState.selectedDateMillis != null
                ) {
                    Text(stringResource(R.string.cycle_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text(stringResource(R.string.cycle_sheet_cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun DaySheet(
    draft: CycleDayDraft,
    isToday: Boolean,
    onDismiss: () -> Unit,
    onUpdate: ((CycleDayDraft) -> CycleDayDraft) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    hasPeriod: Boolean,
    onPeriod: () -> Unit,
    error: StringResource? = null
) {
    var confirmClear by rememberSaveable(draft.date.toEpochDays()) { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VdvoemSpacing.screenHorizontal)
                .padding(bottom = VdvoemSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
            ) {
                Text(
                    text = Dates.format(draft.date),
                    style = MaterialTheme.typography.titleLarge
                )
                if (isToday) {
                    InfoPill(text = stringResource(R.string.cycle_sheet_day_today))
                }
            }
            OutlinedButton(onClick = onPeriod, modifier = Modifier.fillMaxWidth()) {
                Icon(
                    imageVector = Icons.Filled.DateRange,
                    contentDescription = null,
                    modifier = Modifier.size(VdvoemSizes.iconMd)
                )
                Spacer(Modifier.width(VdvoemSpacing.sm))
                Text(
                    stringResource(
                        if (hasPeriod) R.string.cycle_day_edit_period else R.string.cycle_day_add_period
                    )
                )
            }
            Text(
                text = stringResource(R.string.cycle_day_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.cycle_field_flow),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)) {
                listOf(Flow.NONE, Flow.LIGHT, Flow.MEDIUM, Flow.HEAVY).forEach { flow ->
                    FilterChip(
                        selected = draft.flow == flow,
                        onClick = { onUpdate { it.copy(flow = flow) } },
                        label = { Text(flowLabel(flow)) }
                    )
                }
            }
            Text(
                text = stringResource(R.string.cycle_sheet_symptoms),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)) {
                symptomKeys.forEach { key ->
                    val label = symptomLabel(key) ?: return@forEach
                    val selected = key in draft.symptoms
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onUpdate { current ->
                                val next = current.symptoms.toMutableSet()
                                if (selected) next.remove(key) else next.add(key)
                                current.copy(symptoms = next)
                            }
                        },
                        label = { Text(label) }
                    )
                }
            }
            Text(
                text = stringResource(R.string.cycle_sheet_mood),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)) {
                moodKeys.forEach { key ->
                    val label = moodLabel(key) ?: return@forEach
                    FilterChip(
                        selected = draft.mood == key,
                        onClick = {
                            onUpdate { current ->
                                current.copy(mood = if (current.mood == key) "" else key)
                            }
                        },
                        label = { Text(label) }
                    )
                }
            }
            OutlinedTextField(
                value = draft.weight,
                onValueChange = { value -> onUpdate { it.copy(weight = value, weightError = false) } },
                label = { Text(stringResource(R.string.cycle_sheet_weight)) },
                isError = draft.weightError,
                supportingText = if (draft.weightError) {
                    { Text(stringResource(R.string.cycle_error_weight)) }
                } else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = draft.note,
                onValueChange = { value -> onUpdate { it.copy(note = value) } },
                label = { Text(stringResource(R.string.cycle_sheet_note)) },
                placeholder = { Text(stringResource(R.string.cycle_sheet_note_hint)) },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            error?.let { message ->
                Text(
                    text = stringResource(message),
                    style = MaterialTheme.typography.bodySmall,
                    color = adaptiveContentColor(MaterialTheme.colorScheme.error)
                )
            }
            OutlinedButton(onClick = onSave, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.cycle_sheet_save))
            }
            if (draft.hasRecord) {
                TextButton(
                    onClick = { confirmClear = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(text = stringResource(R.string.cycle_sheet_clear))
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.cycle_clear_confirm_title)) },
            text = { Text(stringResource(R.string.cycle_clear_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        onClear()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.cycle_sheet_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.cycle_sheet_cancel))
                }
            }
        )
    }
}

@Composable
private fun flowLabel(flow: Flow): String = when (flow) {
    Flow.NONE -> stringResource(R.string.cycle_flow_none)
    Flow.LIGHT -> stringResource(R.string.cycle_flow_light)
    Flow.MEDIUM -> stringResource(R.string.cycle_flow_medium)
    Flow.HEAVY -> stringResource(R.string.cycle_flow_heavy)
}

@Composable
private fun symptomLabel(key: String): String? = when (key) {
    "cramps" -> stringResource(R.string.cycle_symptom_cramps)
    "headache" -> stringResource(R.string.cycle_symptom_headache)
    "backache" -> stringResource(R.string.cycle_symptom_backache)
    "acne" -> stringResource(R.string.cycle_symptom_acne)
    "bloating" -> stringResource(R.string.cycle_symptom_bloating)
    "fatigue" -> stringResource(R.string.cycle_symptom_fatigue)
    "nausea" -> stringResource(R.string.cycle_symptom_nausea)
    "breasts" -> stringResource(R.string.cycle_symptom_breasts)
    "sleep" -> stringResource(R.string.cycle_symptom_sleep)
    else -> null
}

@Composable
private fun moodLabel(key: String): String? = when (key) {
    "happy" -> stringResource(R.string.cycle_mood_happy)
    "calm" -> stringResource(R.string.cycle_mood_calm)
    "sad" -> stringResource(R.string.cycle_mood_sad)
    "irritable" -> stringResource(R.string.cycle_mood_irritable)
    "anxious" -> stringResource(R.string.cycle_mood_anxious)
    "energetic" -> stringResource(R.string.cycle_mood_energetic)
    else -> null
}

@Composable
private fun heroTitle(hero: CycleHero): String {
    val until = hero.daysUntilPeriod
    val expectedStart = hero.expectedStart
    return when {
        hero.periodToday -> stringResource(
            R.string.cycle_hero_period_day,
            hero.cycleDay.coerceAtLeast(1)
        )
        hero.expectedDatePassed && expectedStart != null -> stringResource(
            R.string.cycle_hero_expected_passed,
            Dates.format(expectedStart)
        )
        until == null || expectedStart == null -> stringResource(
            if (hero.ongoing) R.string.cycle_hero_ongoing else R.string.cycle_hero_unknown
        )
        until < 0L -> stringResource(R.string.cycle_hero_expected_passed, Dates.format(expectedStart))
        until == 0L -> stringResource(R.string.cycle_hero_today)
        else -> pluralStringResource(R.plurals.cycle_days_left, until.toInt(), until.toInt())
    }
}

@Composable
private fun heroSubtitle(hero: CycleHero): String {
    val previous = hero.previousLength
    return when {
        hero.ongoing -> stringResource(R.string.cycle_period_end_unknown)
        hero.expectedStart != null && !hero.expectedDatePassed -> stringResource(
            R.string.cycle_hero_expected_date,
            Dates.format(hero.expectedStart)
        )
        previous != null -> pluralStringResource(
            R.plurals.cycle_cycle_lasted,
            previous,
            previous
        )

        else -> stringResource(R.string.cycle_estimate_needs_data)
    }
}

@Composable
private fun estimateSourceLabel(source: CycleEstimateSource): String = stringResource(
    when (source) {
        CycleEstimateSource.NONE -> R.string.cycle_estimate_source_none
        CycleEstimateSource.SETTINGS -> R.string.cycle_estimate_source_settings
        CycleEstimateSource.HISTORY_PRELIMINARY -> R.string.cycle_estimate_source_preliminary
        CycleEstimateSource.HISTORY -> R.string.cycle_estimate_source_history
    }
)

@Composable
private fun monthLabel(month: CycleMonth): String {
    val months = stringArrayResource(R.array.cycle_months)
    return "${months[month.monthNumber - 1]} ${month.year}"
}

@Preview
@Composable
private fun CycleHeroPreview() {
    VdvoemTheme {
        Column(modifier = Modifier.padding(VdvoemSpacing.screenHorizontal)) {
            CycleHeroCard(
                hero = CycleHero(
                    hasData = true,
                    periodToday = false,
                    cycleDay = 32,
                    daysUntilPeriod = -3,
                    previousLength = 29,
                    averageLength = 29,
                    expectedStart = Dates.today().minusDays(3),
                    expectedDatePassed = true,
                    estimateSource = CycleEstimateSource.HISTORY
                )
            )
        }
    }
}

@Preview
@Composable
private fun CycleActionsPreview() {
    VdvoemTheme {
        Column(modifier = Modifier.padding(VdvoemSpacing.screenHorizontal)) {
            CycleActions(onPeriod = {}, onSymptoms = {}, onNote = {}, onSettings = {})
        }
    }
}

@Composable
private fun CyclePeriodCard(start: LocalDate, endInclusive: LocalDate?, onClick: () -> Unit) {
    VdvoemCard(onClick = onClick) {
        Text(
            text = stringResource(R.string.cycle_period_start_value, Dates.format(start)),
            style = MaterialTheme.typography.titleSmall
        )
        Spacer(Modifier.height(VdvoemSpacing.xs))
        Text(
            text = endInclusive?.let { end ->
                stringResource(R.string.cycle_period_end_value, Dates.format(end))
            } ?: stringResource(R.string.cycle_period_end_unknown),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(VdvoemSpacing.sm))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
        ) {
            Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = null,
                modifier = Modifier.size(VdvoemSizes.iconSm)
            )
            Text(
                text = stringResource(R.string.cycle_period_edit),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Preview
@Composable
private fun CycleCalendarPreview() {
    VdvoemTheme {
        val month = CycleMonth.now()
        val marks = (1..month.lengthOfMonth()).associate { dayOfMonth ->
            val date = month.atDay(dayOfMonth)
            date to CycleDayMark(
                date = date,
                isToday = dayOfMonth == 16,
                isSelected = dayOfMonth == 18,
                period = dayOfMonth in 5..9,
                forecast = dayOfMonth in 26..30,
                ovulation = dayOfMonth == 13,
                fertile = dayOfMonth in 11..15,
                hasRecord = dayOfMonth == 18
            )
        }
        Column(modifier = Modifier.padding(VdvoemSpacing.screenHorizontal)) {
            CycleCalendarCard(
                month = month,
                weekOffset = month.atDay(1).dayOfWeek.isoDayNumber - 1,
                marks = marks,
                onPreviousMonth = {},
                onNextMonth = {},
                onDayClick = {}
            )
        }
    }
}

@Preview
@Composable
private fun CycleDaySheetPreview() {
    VdvoemTheme {
        DaySheet(
            draft = CycleDayDraft(date = Dates.today(), period = true, hasRecord = true),
            isToday = true,
            onDismiss = {},
            onUpdate = {},
            onSave = {},
            onClear = {},
            hasPeriod = true,
            onPeriod = {}
        )
    }
}

@Preview
@Composable
private fun CyclePeriodCardPreview() {
    VdvoemTheme {
        Column(
            modifier = Modifier.padding(VdvoemSpacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
        ) {
            CyclePeriodCard(
                start = LocalDate(2026, 11, 1),
                endInclusive = LocalDate(2026, 11, 4),
                onClick = {}
            )
            CyclePeriodCard(start = LocalDate(2026, 12, 1), endInclusive = null, onClick = {})
        }
    }
}
