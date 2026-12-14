package app.vdvoem.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import app.vdvoem.core.ui.components.VdvoemAlertDialog as AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import app.vdvoem.core.ui.components.VdvoemDatePickerDialog as DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.vdvoem.core.ui.components.VdvoemModalBottomSheet as ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import app.vdvoem.core.ui.components.VdvoemSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import org.jetbrains.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.vdvoem.resources.*
import app.vdvoem.resources.Res as R
import org.jetbrains.compose.resources.StringResource
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.Poke
import app.vdvoem.core.domain.model.SharedTask
import app.vdvoem.core.domain.module.AppModule
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.domain.time.Dates
import kotlinx.datetime.LocalDate
import app.vdvoem.core.domain.time.*
import app.vdvoem.feature.notes.data.Note
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemScreenHeading
import app.vdvoem.core.ui.components.VdvoemCheckbox as Checkbox
import app.vdvoem.core.ui.components.VdvoemFilledTonalButton as FilledTonalButton
import app.vdvoem.core.ui.components.VdvoemOutlinedButton as OutlinedButton
import app.vdvoem.core.ui.components.VdvoemRadioButton as RadioButton
import app.vdvoem.core.ui.components.VdvoemTextButton as TextButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.readableContentColor
import app.vdvoem.core.ui.theme.containerBackgroundColor
import app.vdvoem.core.ui.theme.modernDesignEnabled
import app.vdvoem.core.domain.cycle.CyclePhase
import app.vdvoem.core.domain.cycle.CycleStats
import app.vdvoem.data.CountdownConfig
import app.vdvoem.data.HomePreferences
import app.vdvoem.data.HomeWidget
import kotlin.math.absoluteValue
import app.vdvoem.ui.presents.PresentsModule

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun DashboardScreen(
    modules: List<AppModule>,
    pair: Pair?,
    events: List<CalendarEvent>,
    eventCount: Int,
    wishCount: Int,
    giftCount: Int,
    widgets: List<HomeWidget>,
    lastPoke: String?,
    pokes: List<Poke> = emptyList(),
    sentPokeIds: Set<String> = emptySet(),
    cycleStats: CycleStats? = null,
    refreshing: Boolean = false,
    /** Синхронизация настроена и включена: подсказки «увидит после синхронизации» не нужны. */
    syncReady: Boolean = true,
    /** Сегодняшняя дата: приходит из состояния, чтобы шторка и уроки жили по одному дню. */
    today: LocalDate,
    /** Уроки сегодняшнего дня — для шторки «Сегодня». */
    todayLessons: List<Lesson> = emptyList(),
    /** Общие дела со сроком сегодня, просроченные и без срока — для шторки «Сегодня». */
    todayTasks: List<SharedTask> = emptyList(),
    /** Все актуальные общие дела — для плитки на главной. */
    activeTasks: List<SharedTask> = emptyList(),
    /** Несколько последних личных заметок для плитки и шторки «Сегодня». */
    todayNotes: List<Note> = emptyList(),
    taskError: StringResource? = null,
    todayTasksLoadFailed: Boolean = false,
    todayNotesLoadFailed: Boolean = false,
    onDismissTaskError: () -> Unit = {},
    /** Ближайшие события в пределах срока напоминаний. */
    upcomingEvents: List<TodayEvent> = emptyList(),
    onRefresh: () -> Unit = {},
    onWidgetsChange: (List<HomeWidget>) -> Unit,
    onAddWidget: (String) -> Unit,
    onSendPoke: (String) -> Unit,
    onOpenModule: (AppModule) -> Unit,
    onOpenStore: () -> Unit,
    onOpenWishes: () -> Unit,
    onOpenGifts: () -> Unit,
    onOpenQuizzes: () -> Unit,
    onOpenCycle: () -> Unit,
    onOpenProductivity: () -> Unit = {},
    onOpenPairEditor: () -> Unit,
    onOpenCalendar: () -> Unit,
    onTaskToggle: (SharedTask) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showPokeDialog by rememberSaveable { mutableStateOf(false) }
    var showPokeHistory by rememberSaveable { mutableStateOf(false) }
    var showToday by rememberSaveable { mutableStateOf(false) }
    var showWidgetPicker by rememberSaveable { mutableStateOf(false) }
    var configWidgetId by rememberSaveable { mutableStateOf<String?>(null) }
    val enabledRoutes = remember(modules) { modules.map { it.route }.toSet() }
    // Блоки шторки повторяют навигацию: нет модуля — нет и раздела, а не «уроков нет».
    val lessonsAvailable = "timetable" in enabledRoutes
    val eventsAvailable = "calendar" in enabledRoutes
    val productivityAvailable = "productivity" in enabledRoutes
    val todayLessonsVisible = remember(todayLessons, lessonsAvailable) {
        if (lessonsAvailable) todayLessons else emptyList()
    }
    val visibleEvents = remember(upcomingEvents, eventsAvailable) {
        if (eventsAvailable) upcomingEvents else emptyList()
    }
    val visibleWidgets = remember(widgets, enabledRoutes) {
        widgets.filter { widgetAvailable(it.type, enabledRoutes) }
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize()
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = VdvoemSpacing.screenHorizontal,
            end = VdvoemSpacing.screenHorizontal,
            top = VdvoemSpacing.sm,
            bottom = VdvoemSpacing.listBottom
        ),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        item(key = "home_heading") {
            VdvoemScreenHeading(
                title = stringResource(R.string.title_home),
                leading = {
                    val pairAction = stringResource(R.string.pair_account_action)
                    val initials = listOfNotNull(
                        pair?.nameA?.trim()?.firstOrNull(),
                        pair?.nameB?.trim()?.firstOrNull()
                    ).joinToString("").uppercase()
                    IconButton(
                        onClick = onOpenPairEditor,
                        modifier = Modifier.semantics { contentDescription = pairAction }
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(VdvoemSizes.avatarAccount)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (initials.isEmpty()) {
                                    Icon(
                                        imageVector = Icons.Filled.Person,
                                        contentDescription = null,
                                        tint = adaptiveContentColor(MaterialTheme.colorScheme.onPrimaryContainer),
                                        modifier = Modifier.size(VdvoemSizes.iconMd)
                                    )
                                } else {
                                    Text(
                                        text = initials.take(2),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = adaptiveContentColor(MaterialTheme.colorScheme.onPrimaryContainer)
                                    )
                                }
                            }
                        }
                    }
                }
            )
        }

        item(key = "pair") {
            PairCard(
                pair = pair,
                lastPoke = lastPoke,
                onEditPair = onOpenPairEditor,
                onPoke = { showPokeDialog = true },
                hasUpcomingEvents = visibleEvents.any { !it.isBirthday },
                onOpenToday = { showToday = true }
            )
        }

        if (modules.any { it is app.vdvoem.feature.support.SupportModule }) {
            item(key = "need_now") { app.vdvoem.feature.support.NeedHomeAction() }
        }

        modules.find { it is app.vdvoem.feature.mood.MoodModule }?.let { mood ->
            item(key = "mood_today") {
                app.vdvoem.feature.mood.MoodHomeCard(onOpen = { onOpenModule(mood) })
            }
        }

        if (pokes.isNotEmpty()) {
            item(key = "poke_history") {
                TextButton(onClick = { showPokeHistory = true }) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = null,
                        modifier = Modifier.size(VdvoemSizes.iconSm)
                    )
                    Spacer(modifier = Modifier.size(VdvoemSpacing.xs))
                    Text(stringResource(R.string.poke_history_title))
                }
            }
        }

        item(key = "widgets_header") {
            SectionHeader(
                title = stringResource(R.string.dashboard_widgets_title),
                modifier = Modifier.padding(top = VdvoemSpacing.sm),
                trailing = {
                    IconButton(onClick = { showWidgetPicker = true }) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.dashboard_widget_add)
                        )
                    }
                }
            )
        }

        item(key = "widgets") {
            WidgetGrid(
                widgets = visibleWidgets,
                events = events,
                pair = pair,
                eventCount = eventCount,
                wishCount = wishCount,
                giftCount = giftCount,
                enabledModules = modules.size,
                cycleStats = cycleStats,
                activeTasks = activeTasks,
                notes = todayNotes,
                tasksLoadFailed = todayTasksLoadFailed,
                notesLoadFailed = todayNotesLoadFailed,
                onOpenCycle = onOpenCycle,
                onOpenPair = onOpenPairEditor,
                onOpenCalendar = onOpenCalendar,
                onOpenWishes = onOpenWishes,
                onOpenGifts = onOpenGifts,
                onOpenQuizzes = onOpenQuizzes,
                onOpenStore = onOpenStore,
                onOpenProductivity = onOpenProductivity,
                onAddWidget = { showWidgetPicker = true },
                onConfigure = { id -> configWidgetId = id }
            )
        }
    }
    }

    if (showWidgetPicker) {
        WidgetPickerSheet(
            widgets = widgets,
            enabledRoutes = enabledRoutes,
            events = events,
            pair = pair,
            onAdd = { type -> onAddWidget(type) },
            onChange = onWidgetsChange,
            onConfigure = { id ->
                configWidgetId = id
                showWidgetPicker = false
            },
            onDismiss = { showWidgetPicker = false }
        )
    }

    val configTarget = widgets.firstOrNull { it.id == configWidgetId }
    if (configTarget != null) {
        CountdownSettingsSheet(
            widget = configTarget,
            events = events,
            pair = pair,
            onChange = { updated ->
                onWidgetsChange(widgets.map { if (it.id == updated.id) updated else it })
            },
            onDelete = {
                onWidgetsChange(widgets.filterNot { it.id == configTarget.id })
                configWidgetId = null
            },
            onDismiss = { configWidgetId = null }
        )
    }

    if (showPokeDialog) {
        PokeDialog(
            syncReady = syncReady,
            onDismiss = { showPokeDialog = false },
            onSend = { text ->
                onSendPoke(text)
                showPokeDialog = false
            },
            onOpenHistory = {
                showPokeDialog = false
                showPokeHistory = true
            }
        )
    }

    if (showPokeHistory) {
        PokeHistorySheet(
            pokes = pokes,
            sentPokeIds = sentPokeIds,
            onDismiss = { showPokeHistory = false }
        )
    }

    if (showToday) {
        TodaySheet(
            today = today,
            lessons = todayLessonsVisible,
            lessonsAvailable = lessonsAvailable,
            events = visibleEvents,
            eventsAvailable = eventsAvailable,
            tasks = todayTasks,
            notes = todayNotes,
            taskError = taskError,
            tasksLoadFailed = todayTasksLoadFailed,
            notesLoadFailed = todayNotesLoadFailed,
            onDismissTaskError = onDismissTaskError,
            productivityAvailable = productivityAvailable,
            onOpenProductivity = {
                onOpenProductivity()
                showToday = false
            },
            onTaskToggle = onTaskToggle,
            onDismiss = { showToday = false }
        )
    }
}

/** Одна карточка пары с компактной или классической компоновкой. */
@Composable
private fun PairCard(
    pair: Pair?,
    lastPoke: String?,
    hasUpcomingEvents: Boolean,
    onEditPair: () -> Unit,
    onPoke: () -> Unit,
    onOpenToday: () -> Unit
) {
    val modernDesign = modernDesignEnabled()
    VdvoemCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        onClick = onEditPair
    ) {
        if (modernDesign) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
                ) {
                    PairAvatar(name = pair?.nameA)
                    PairAvatar(name = pair?.nameB)
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs)
                ) {
                    if (pair != null) {
                        Text(
                            text = stringResource(R.string.pair_dialog_title),
                            style = MaterialTheme.typography.bodySmall,
                            color = pairContentColor(alpha = 0.8f)
                        )
                    }
                    Text(
                        text = if (pair == null) {
                            stringResource(R.string.dashboard_hero_title)
                        } else {
                            stringResource(
                                R.string.dashboard_pair_names,
                                pair.nameA.ifBlank { stringResource(R.string.pair_field_you) },
                                pair.nameB.ifBlank { stringResource(R.string.pair_field_partner) }
                            )
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = adaptiveContentColor(MaterialTheme.colorScheme.onPrimaryContainer)
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = pairContentColor(alpha = 0.8f),
                    modifier = Modifier.size(VdvoemSizes.iconSm)
                )
            }
        } else {
            PairPortraits(pair = pair, onPoke = onPoke)
        }

        Spacer(modifier = Modifier.height(if (modernDesign) VdvoemSpacing.md else VdvoemSpacing.lg))

        if (pair == null) {
            if (!modernDesign) {
                Text(
                    text = stringResource(R.string.dashboard_hero_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = adaptiveContentColor(MaterialTheme.colorScheme.onPrimaryContainer),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
            }
            Text(
                text = stringResource(
                    if (modernDesign) R.string.dashboard_pair_setup_hint else R.string.dashboard_hero_text
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = pairContentColor(alpha = 0.8f),
                textAlign = if (modernDesign) TextAlign.Start else TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(VdvoemSpacing.md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(
                    VdvoemSpacing.sm,
                    if (modernDesign) Alignment.Start else Alignment.CenterHorizontally
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onEditPair,
                    modifier = Modifier.weight(1f, fill = false),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        contentColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Text(stringResource(R.string.dashboard_setup_pair))
                }
                if (modernDesign) PairPokeButton(onClick = onPoke)
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackActions = maxWidth < VdvoemSizes.widgetWidth * LocalDensity.current.fontScale +
                    VdvoemSizes.minimumTouchTarget * 2 + VdvoemSpacing.sm
                if (!modernDesign) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.lg)
                    ) {
                        PairDays(pair = pair)
                        // Отдельная строка не перекрывает длинные имена и большие аватары.
                        TodayButton(hasEvents = hasUpcomingEvents, onClick = onOpenToday)
                    }
                } else if (stackActions) {
                    Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                        PairDays(pair = pair)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PairPokeButton(onClick = onPoke)
                            TodayButton(hasEvents = hasUpcomingEvents, onClick = onOpenToday)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
                    ) {
                        PairDays(pair = pair, modifier = Modifier.weight(1f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PairPokeButton(onClick = onPoke)
                            TodayButton(hasEvents = hasUpcomingEvents, onClick = onOpenToday)
                        }
                    }
                }
            }
            if (!lastPoke.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
                Text(
                    text = stringResource(R.string.dashboard_poke_last, lastPoke),
                    style = MaterialTheme.typography.bodySmall,
                    color = pairContentColor(alpha = 0.8f),
                    textAlign = if (modernDesign) TextAlign.Start else TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun PairPortraits(pair: Pair?, onPoke: () -> Unit) {
    val nameA = pair?.nameA?.takeIf { it.isNotBlank() } ?: stringResource(R.string.pair_field_you)
    val nameB = pair?.nameB?.takeIf { it.isNotBlank() } ?: stringResource(R.string.pair_field_partner)
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val minimumWidth = (VdvoemSizes.avatarLg * 2 +
            maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget) + VdvoemSpacing.sm * 2) *
            LocalDensity.current.fontScale
        if (maxWidth < minimumWidth) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
            ) {
                PairAvatar(name = pair?.nameA, caption = nameA)
                PairPokeButton(onClick = onPoke)
                PairAvatar(name = pair?.nameB, caption = nameB)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
            ) {
                PairAvatar(name = pair?.nameA, caption = nameA, modifier = Modifier.weight(1f))
                PairPokeButton(onClick = onPoke)
                PairAvatar(name = pair?.nameB, caption = nameB, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PairAvatar(name: String?, caption: String? = null, modifier: Modifier = Modifier) {
    val modernDesign = modernDesignEnabled()
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            modifier = Modifier.size(if (modernDesign) VdvoemSizes.avatarSm else VdvoemSizes.avatarLg),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                val letter = name?.trim()?.firstOrNull()?.uppercase()
                if (letter == null) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = null,
                        modifier = Modifier.size(if (modernDesign) VdvoemSizes.iconMd else VdvoemSizes.iconLg)
                    )
                } else {
                    Text(
                        text = letter,
                        style = if (modernDesign) MaterialTheme.typography.labelLarge else MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        if (caption != null) {
            Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = pairContentColor(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun PairDays(pair: Pair, modifier: Modifier = Modifier) {
    val modernDesign = modernDesignEnabled()
    val textAlign = if (modernDesign) TextAlign.Start else TextAlign.Center
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(if (modernDesign) VdvoemSpacing.xxs else VdvoemSpacing.xs),
        horizontalAlignment = if (modernDesign) Alignment.Start else Alignment.CenterHorizontally
    ) {
        // У старых пар дата может отсутствовать: не считаем дни от 1 января 1970.
        if (pair.sinceMillis > 0) {
            val days = Dates.daysUntil(Dates.today(), Dates.toLocalDate(pair.sinceMillis))
            if (!modernDesign) {
                Text(
                    text = days.toString(),
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = textAlign,
                    color = adaptiveContentColor(MaterialTheme.colorScheme.onPrimaryContainer)
                )
            }
            Text(
                text = if (modernDesign) {
                    pluralStringResource(R.plurals.dashboard_days_together, days.toInt(), days)
                } else {
                    pluralStringResource(R.plurals.dashboard_days_word, days.toInt())
                },
                style = if (modernDesign) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = textAlign,
                color = adaptiveContentColor(MaterialTheme.colorScheme.onPrimaryContainer)
            )
            Text(
                text = stringResource(
                    R.string.dashboard_pair_since,
                    Dates.format(Dates.toLocalDate(pair.sinceMillis))
                ),
                style = MaterialTheme.typography.bodySmall,
                textAlign = textAlign,
                color = pairContentColor(alpha = 0.8f)
            )
        } else {
            Text(
                text = stringResource(R.string.dashboard_pair_since_missing),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = textAlign,
                color = pairContentColor(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun PairPokeButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Filled.Favorite,
            contentDescription = stringResource(R.string.dashboard_poke),
            tint = adaptiveContentColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.size(VdvoemSizes.iconLg)
        )
    }
}

/**
 * Круглая кнопка «Сегодня» рядом с аватарами; точка есть только при событии.
 */
@Composable
private fun TodayButton(
    hasEvents: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Экранный диктор сообщает о событии, не озвучивая число уроков.
    val description = buildString {
        append(stringResource(R.string.dashboard_today))
        if (hasEvents) {
            append(", ")
            append(stringResource(R.string.dashboard_today_cd_events))
        }
    }
    Box(modifier = modifier.size(VdvoemSizes.touchTarget.coerceAtLeast(VdvoemSizes.minimumTouchTarget))) {
        IconButton(onClick = onClick) {
            Box(
                modifier = Modifier
                    .size(VdvoemSizes.roundButton)
                    .background(
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.DateRange,
                    contentDescription = description,
                    tint = adaptiveContentColor(MaterialTheme.colorScheme.onPrimaryContainer),
                    modifier = Modifier.size(VdvoemSizes.iconMd)
                )
            }
        }
        // Точка «есть событие» не зависит от наличия уроков.
        if (hasEvents) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = -VdvoemSpacing.xs, y = -VdvoemSpacing.xs)
                    .size(VdvoemSizes.dot)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
            )
        }
    }
}

/** Шторка «Сегодня»: уроки, события, общие дела и личные заметки. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodaySheet(
    today: LocalDate,
    lessons: List<Lesson>,
    lessonsAvailable: Boolean,
    events: List<TodayEvent>,
    eventsAvailable: Boolean,
    tasks: List<SharedTask>,
    notes: List<Note>,
    productivityAvailable: Boolean,
    onOpenProductivity: () -> Unit,
    onTaskToggle: (SharedTask) -> Unit,
    onDismiss: () -> Unit,
    taskError: StringResource? = null,
    tasksLoadFailed: Boolean = false,
    notesLoadFailed: Boolean = false,
    onDismissTaskError: () -> Unit = {}
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = VdvoemSizes.sheetMax)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VdvoemSpacing.screenHorizontal)
                .padding(bottom = VdvoemSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
        ) {
            Text(
                text = stringResource(R.string.dashboard_today),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = Dates.formatWeekday(today),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.size(VdvoemSpacing.xs))

            var hasSection = false

            // Раздел показываем только вместе с его модулем: иначе «уроков нет» врёт,
            // когда уроки просто спрятаны вместе с «Расписанием».
            if (lessonsAvailable) {
                Text(
                    text = stringResource(R.string.dashboard_today_lessons),
                    style = MaterialTheme.typography.titleMedium
                )
                if (lessons.isEmpty()) {
                    Text(
                        text = stringResource(R.string.dashboard_today_lessons_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    lessons.forEach { lesson -> TodayLessonRow(lesson) }
                }
                hasSection = true
            }

            if (eventsAvailable) {
                if (hasSection) HorizontalDivider()
                Text(
                    text = stringResource(R.string.dashboard_today_events),
                    style = MaterialTheme.typography.titleMedium
                )
                if (events.isEmpty()) {
                    Text(
                        text = stringResource(R.string.dashboard_today_events_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    events.forEach { event -> TodayEventRow(event) }
                }
                hasSection = true
            }

            if (productivityAvailable) {
                if (hasSection) HorizontalDivider()
                Text(
                    text = stringResource(R.string.dashboard_today_productivity),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = stringResource(R.string.dashboard_today_tasks),
                    style = MaterialTheme.typography.titleSmall
                )
                taskError?.let { message ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(message),
                            color = adaptiveContentColor(MaterialTheme.colorScheme.error),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismissTaskError) {
                            Text(stringResource(R.string.pair_ok))
                        }
                    }
                }
                if (tasksLoadFailed) {
                    Text(
                        text = stringResource(R.string.dashboard_today_tasks_load_error),
                        style = MaterialTheme.typography.bodyMedium,
                        color = adaptiveContentColor(MaterialTheme.colorScheme.error)
                    )
                } else if (tasks.isEmpty()) {
                    Text(
                        text = stringResource(R.string.dashboard_today_tasks_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    tasks.forEach { task -> TodayTaskRow(task, today, onToggle = { onTaskToggle(task) }) }
                }

                Text(
                    text = stringResource(R.string.dashboard_today_notes),
                    style = MaterialTheme.typography.titleSmall
                )
                if (notesLoadFailed) {
                    Text(
                        text = stringResource(R.string.dashboard_today_notes_load_error),
                        style = MaterialTheme.typography.bodyMedium,
                        color = adaptiveContentColor(MaterialTheme.colorScheme.error)
                    )
                } else if (notes.isEmpty()) {
                    Text(
                        text = stringResource(R.string.dashboard_today_notes_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    notes.forEach { note -> TodayNoteRow(note) }
                }
                TextButton(onClick = onOpenProductivity) {
                    Text(stringResource(R.string.dashboard_today_productivity_open))
                }
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(stringResource(R.string.connect_done))
            }
        }
    }
}

/** Активное общее дело: можно отметить выполненным прямо из шторки. */
@Composable
private fun TodayTaskRow(task: SharedTask, today: LocalDate, onToggle: () -> Unit) {
    val dueDate = task.dueAt?.let(Dates::toLocalDate)
    val isOverdue = dueDate?.isBefore(today) == true
    val toggleLabel = stringResource(R.string.dashboard_today_task_mark_done, task.title)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = VdvoemSpacing.xs),
        verticalAlignment = Alignment.Top
    ) {
        Checkbox(
            checked = task.isCompleted,
            onCheckedChange = { onToggle() },
            modifier = Modifier.semantics {
                contentDescription = toggleLabel
            }
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = VdvoemSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs)
        ) {
            Text(task.title, style = MaterialTheme.typography.bodyLarge)
            if (task.note.isNotBlank()) {
                Text(
                    text = task.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            dueDate?.let { date ->
                Text(
                    text = stringResource(
                        if (isOverdue) R.string.dashboard_today_task_overdue else R.string.dashboard_today_task_due,
                        Dates.format(date)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOverdue) adaptiveContentColor(MaterialTheme.colorScheme.error) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Личная заметка показывается как короткий просмотр; редактирование остаётся на общем экране. */
@Composable
private fun TodayNoteRow(note: Note) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = VdvoemSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs)
    ) {
        Text(
            text = note.title.ifBlank { stringResource(R.string.dashboard_today_note_untitled) },
            style = MaterialTheme.typography.bodyLarge
        )
        if (note.preview.isNotBlank()) {
            Text(
                text = note.preview,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Preview(showBackground = true, locale = "ru")
@Composable
private fun TodayButtonPreview() {
    VdvoemTheme {
        Surface(color = MaterialTheme.colorScheme.primaryContainer) {
            Row(modifier = Modifier.padding(VdvoemSpacing.md)) {
                TodayButton(hasEvents = false, onClick = {})
                TodayButton(hasEvents = true, onClick = {})
            }
        }
    }
}

@Preview(showBackground = true, locale = "ru", widthDp = 400)
@Preview(showBackground = true, locale = "ru", widthDp = 800, heightDp = 360)
@Composable
private fun PairCardPreview() {
    PairCardDesignPreview(modernDesign = true)
}

@Preview(showBackground = true, locale = "ru", widthDp = 400)
@Composable
private fun ClassicPairCardPreview() {
    PairCardDesignPreview(modernDesign = false)
}

@Composable
private fun PairCardDesignPreview(modernDesign: Boolean) {
    VdvoemTheme(appearance = AppearanceSettings(modernDesign = modernDesign)) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.padding(VdvoemSpacing.screenHorizontal)) {
                PairCard(
                    pair = Pair(
                        id = "preview",
                        nameA = "Александра",
                        nameB = "Константин",
                        sinceMillis = Dates.startOfDay(LocalDate.of(2024, 2, 14))
                    ),
                    lastPoke = null,
                    hasUpcomingEvents = true,
                    onEditPair = {},
                    onPoke = {},
                    onOpenToday = {}
                )
            }
        }
    }
}

@Preview(showBackground = true, locale = "ru", widthDp = 360)
@Composable
private fun EmptyPairCardPreview() {
    VdvoemTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.padding(VdvoemSpacing.screenHorizontal)) {
                PairCard(
                    pair = null,
                    lastPoke = null,
                    hasUpcomingEvents = false,
                    onEditPair = {},
                    onPoke = {},
                    onOpenToday = {}
                )
            }
        }
    }
}

@Preview(showBackground = true, locale = "ru")
@Composable
private fun TodayNotesAndTasksPreview() {
    val today = LocalDate.of(2026, 12, 3)
    VdvoemTheme {
        TodaySheet(
            today = today,
            lessons = emptyList(),
            lessonsAvailable = false,
            events = emptyList(),
            eventsAvailable = false,
            tasks = listOf(
                SharedTask(
                    id = "preview",
                    title = "Купить продукты",
                    note = "Хлеб и молоко",
                    dueAt = Dates.startOfDay(today)
                )
            ),
            notes = listOf(
                Note(id = "preview", title = "Планы", body = "Выбрать место для прогулки", createdAt = 0, updatedAt = 0)
            ),
            productivityAvailable = true,
            onOpenProductivity = {},
            onTaskToggle = {},
            onDismiss = {}
        )
    }
}

/** Событие и сколько до него осталось: «сегодня», «завтра» или «через N дней». */
@Composable
private fun TodayEventRow(event: TodayEvent) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = VdvoemSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
    ) {
        Icon(
            imageVector = if (event.isBirthday) Icons.Filled.Favorite else Icons.Filled.DateRange,
            contentDescription = null,
            tint = adaptiveContentColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.size(VdvoemSizes.iconSm)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (event.isBirthday) {
                    stringResource(R.string.dashboard_today_birthday, event.title)
                } else {
                    event.title
                },
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = eventCountdownText(event.daysUntil),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun eventCountdownText(daysUntil: Long): String {
    val days = daysUntil.toInt()
    return when (days) {
        0 -> stringResource(R.string.dashboard_today_event_today)
        1 -> stringResource(R.string.dashboard_today_event_tomorrow)
        else -> pluralStringResource(R.plurals.dashboard_today_event_in_days, days, days)
    }
}

/** Одна строка урока: время, предмет, кабинет и кто берёт учебник. */
@Composable
private fun TodayLessonRow(lesson: Lesson) {
    val details = buildList {
        if (lesson.room.isNotBlank()) add(stringResource(R.string.dashboard_today_room, lesson.room))
        if (lesson.textbookBy.isNotBlank()) add(stringResource(R.string.dashboard_today_textbook, lesson.textbookBy))
    }.joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = VdvoemSpacing.xs),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
    ) {
        Text(
            text = lesson.timeRange,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(min = VdvoemSizes.timeColumn)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = lesson.subject,
                style = MaterialTheme.typography.bodyLarge
            )
            if (details.isNotEmpty()) {
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun QuickCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    container: Color,
    onContainer: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    VdvoemCard(
        containerColor = container,
        modifier = modifier,
        onClick = onClick
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = onContainer,
            modifier = Modifier.size(VdvoemSizes.iconLg)
        )
        Spacer(modifier = Modifier.size(VdvoemSpacing.md))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = onContainer
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = onContainer.copy(alpha = 0.8f)
        )
    }
}

/** Число колонок учитывает доступную ширину и масштаб шрифта; порядок задаёт пользователь. */
@Composable
private fun WidgetGrid(
    widgets: List<HomeWidget>,
    events: List<CalendarEvent>,
    pair: Pair?,
    eventCount: Int,
    wishCount: Int,
    giftCount: Int,
    enabledModules: Int,
    cycleStats: CycleStats?,
    activeTasks: List<SharedTask>,
    notes: List<Note>,
    tasksLoadFailed: Boolean,
    notesLoadFailed: Boolean,
    onOpenCycle: () -> Unit,
    onOpenPair: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenWishes: () -> Unit,
    onOpenGifts: () -> Unit,
    onOpenQuizzes: () -> Unit,
    onOpenStore: () -> Unit,
    onOpenProductivity: () -> Unit,
    onAddWidget: () -> Unit,
    onConfigure: (String) -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val minimumCardWidth = (VdvoemSizes.widgetWidth - VdvoemSpacing.sm)
            .coerceAtLeast(VdvoemSizes.minimumTouchTarget) * LocalDensity.current.fontScale
        val columns = if (maxWidth >= minimumCardWidth * 2 + VdvoemSpacing.md) 2 else 1
        // Содержательному превью нужен весь ряд; остальные плитки сохраняют порядок пользователя.
        val rows = remember(widgets, columns) {
            buildList<List<HomeWidget>> {
                val pending = mutableListOf<HomeWidget>()
                widgets.forEach { widget ->
                    if (widget.type == HomePreferences.WIDGET_PRODUCTIVITY) {
                        if (pending.isNotEmpty()) {
                            add(pending.toList())
                            pending.clear()
                        }
                        add(listOf(widget))
                    } else {
                        pending.add(widget)
                        if (pending.size == columns) {
                            add(pending.toList())
                            pending.clear()
                        }
                    }
                }
                if (pending.isNotEmpty()) add(pending.toList())
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
                ) {
                    row.forEach { widget ->
                        when (widget.type) {
                            HomePreferences.WIDGET_COUNTDOWN -> {
                                val result = resolveCountdown(widget.config, events, pair)
                                val autoTitle = when (widget.config.target) {
                                    CountdownConfig.TARGET_PAIR ->
                                        stringResource(R.string.countdown_target_pair)
                                    CountdownConfig.TARGET_BIRTHDAY_A ->
                                        if (pair != null) stringResource(R.string.countdown_target_birthday, pair.nameA) else null
                                    CountdownConfig.TARGET_BIRTHDAY_B ->
                                        if (pair != null) stringResource(R.string.countdown_target_birthday, pair.nameB) else null
                                    CountdownConfig.TARGET_EVENT ->
                                        events.firstOrNull { it.id == widget.config.eventId }?.title
                                    else -> null
                                }
                                val title = widget.config.title
                                    ?: result?.eventTitle
                                    ?: autoTitle
                                    ?: stringResource(R.string.widget_countdown_title)
                                val days = result?.days
                                WidgetCard(
                                    icon = Icons.Filled.DateRange,
                                    title = title,
                                    value = when {
                                        days == null -> stringResource(R.string.dashboard_widget_empty)
                                        days == 0L -> stringResource(R.string.dashboard_today)
                                        widget.config.isSince -> pluralStringResource(
                                            R.plurals.dashboard_days_short,
                                            days.absoluteValue.toInt(),
                                            days.absoluteValue
                                        )
                                        days < 0L -> pluralStringResource(
                                            R.plurals.widget_days_passed,
                                            (-days).toInt(),
                                            -days
                                        )
                                        else -> pluralStringResource(
                                            R.plurals.dashboard_days_short, days.toInt(), days
                                        )
                                    },
                                    onClick = { onConfigure(widget.id) },
                                    caption = result?.let { countdown ->
                                        if (widget.config.isSince) {
                                            stringResource(
                                                R.string.widget_countdown_since_date,
                                                Dates.format(countdown.date)
                                            )
                                        } else {
                                            Dates.format(countdown.date)
                                        }
                                    },
                                    highlight = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            HomePreferences.WIDGET_EVENT -> WidgetCard(
                                icon = Icons.Filled.DateRange,
                                title = stringResource(R.string.dashboard_upcoming_title),
                                value = pluralStringResource(R.plurals.dashboard_events_count, eventCount, eventCount),
                                onClick = onOpenCalendar,
                                modifier = Modifier.weight(1f)
                            )
                            HomePreferences.WIDGET_WISHES -> WidgetCard(
                                icon = Icons.Filled.Favorite,
                                title = stringResource(R.string.dashboard_wishes_card),
                                value = wishCount.toString(),
                                onClick = onOpenWishes,
                                modifier = Modifier.weight(1f)
                            )
                            HomePreferences.WIDGET_GIFTS -> WidgetCard(
                                icon = Icons.Filled.ShoppingCart,
                                title = stringResource(R.string.dashboard_gifts_card),
                                value = giftCount.toString(),
                                onClick = onOpenGifts,
                                modifier = Modifier.weight(1f)
                            )
                            HomePreferences.WIDGET_TESTS -> WidgetCard(
                                icon = Icons.Filled.Star,
                                title = stringResource(R.string.dashboard_tests_card),
                                value = stringResource(R.string.dashboard_tests_card_subtitle),
                                onClick = onOpenQuizzes,
                                modifier = Modifier.weight(1f)
                            )
                            HomePreferences.WIDGET_TOGETHER -> {
                                val since = pair?.sinceMillis ?: 0L
                                val days = if (since > 0L) {
                                    Dates.daysUntil(Dates.today(), Dates.toLocalDate(since))
                                } else {
                                    0L
                                }
                                WidgetCard(
                                    icon = Icons.Filled.Favorite,
                                    title = stringResource(R.string.widget_together_title),
                                    value = if (since > 0L) {
                                        pluralStringResource(
                                            R.plurals.dashboard_days_word,
                                            days.toInt().coerceAtLeast(0),
                                            days.toInt().coerceAtLeast(0)
                                        )
                                    } else {
                                        stringResource(R.string.widget_together_empty)
                                    },
                                    onClick = onOpenPair,
                                    caption = if (since > 0L) {
                                        stringResource(
                                            R.string.widget_together_since,
                                            Dates.format(Dates.toLocalDate(since))
                                        )
                                    } else {
                                        null
                                    },
                                    highlight = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            HomePreferences.WIDGET_CYCLE -> {
                                val info = cycleStats?.takeIf { it.lastPeriodStart != null }
                                // PERIOD в общем прогнозе подтверждается фактическими датами.
                                val periodRecordedToday = info?.phase == CyclePhase.PERIOD
                                val expected = info?.nextPeriodStart
                                val until = info?.daysUntilNextPeriod
                                val caption = when {
                                    periodRecordedToday -> stringResource(R.string.widget_cycle_period_now)
                                    expected != null && info?.expectedDatePassed == true -> stringResource(
                                        R.string.widget_cycle_expected_missing,
                                        Dates.format(expected)
                                    )
                                    until == 0L -> stringResource(R.string.widget_cycle_period_today)
                                    until != null && until > 0L -> stringResource(
                                        R.string.widget_cycle_approximate_until,
                                        until.toInt()
                                    )
                                    else -> stringResource(R.string.widget_cycle_forecast_unknown)
                                }
                                WidgetCard(
                                    icon = Icons.Filled.Favorite,
                                    title = stringResource(R.string.widget_cycle_title),
                                    value = when {
                                        info == null || info.currentDay <= 0 -> stringResource(R.string.widget_cycle_no_data)
                                        else -> stringResource(R.string.widget_cycle_day, info.currentDay)
                                    },
                                    onClick = onOpenCycle,
                                    caption = caption,
                                    highlight = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            HomePreferences.WIDGET_MODULES -> WidgetCard(
                                icon = Icons.Filled.Star,
                                title = stringResource(R.string.dashboard_modules_title),
                                value = enabledModules.toString(),
                                onClick = onOpenStore,
                                modifier = Modifier.weight(1f)
                            )
                            HomePreferences.WIDGET_PRODUCTIVITY -> ProductivityWidgetCard(
                                tasks = activeTasks,
                                notes = notes,
                                tasksLoadFailed = tasksLoadFailed,
                                notesLoadFailed = notesLoadFailed,
                                onClick = onOpenProductivity,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (row.size < columns && row.first().type != HomePreferences.WIDGET_PRODUCTIVITY) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
            VdvoemCard(
                onClick = onAddWidget,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(VdvoemSizes.iconMd)
                    )
                    Text(
                        text = stringResource(R.string.dashboard_widget_add),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        modifier = Modifier.size(VdvoemSizes.iconSm)
                    )
                }
            }
        }
    }
}

/** Одна ближайшая задача и последняя изменённая заметка; вся плитка открывает продуктивность. */
@Composable
private fun ProductivityWidgetCard(
    tasks: List<SharedTask>,
    notes: List<Note>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tasksLoadFailed: Boolean = false,
    notesLoadFailed: Boolean = false
) {
    val task = remember(tasks) {
        tasks.asSequence()
            .filter { !it.isCompleted && it.deletedAt == null }
            .minWithOrNull(
                compareBy<SharedTask> { it.dueAt ?: Long.MAX_VALUE }
                    .thenByDescending { it.updatedAt }
            )
    }
    val note = remember(notes) { notes.maxByOrNull { it.updatedAt } }
    val taskPreview = when {
        tasksLoadFailed -> stringResource(R.string.dashboard_today_tasks_load_error)
        task == null -> stringResource(R.string.widget_productivity_tasks_empty)
        else -> task.title
    }
    val notePreview = when {
        notesLoadFailed -> stringResource(R.string.dashboard_today_notes_load_error)
        note == null -> stringResource(R.string.widget_productivity_notes_empty)
        else -> listOf(note.title.trim(), note.preview)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" · ")
            .ifBlank { stringResource(R.string.dashboard_today_note_untitled) }
    }
    val openLabel = stringResource(R.string.dashboard_today_productivity_open)

    VdvoemCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .widthIn(min = VdvoemSizes.touchTarget)
            .heightIn(min = VdvoemSizes.minimumTouchTarget)
            .semantics(mergeDescendants = true) {}
            .clickable(
                role = Role.Button,
                onClickLabel = openLabel,
                onClick = onClick
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
        ) {
            Text(
                text = stringResource(R.string.widget_productivity_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(VdvoemSizes.iconSm)
            )
        }
        Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
        ) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = stringResource(R.string.widget_productivity_tasks),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(VdvoemSizes.iconSm)
            )
            Text(
                text = taskPreview,
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    tasksLoadFailed -> adaptiveContentColor(MaterialTheme.colorScheme.error)
                    task == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                },
                // Не обрезаем короткие пустые состояния и сообщения об ошибке при крупном шрифте.
                // Длинное название задачи остаётся компактным превью; полный текст доступен по нажатию.
                maxLines = if (task == null || tasksLoadFailed) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
        ) {
            Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = stringResource(R.string.widget_productivity_notes),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(VdvoemSizes.iconSm)
            )
            Text(
                text = notePreview,
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    notesLoadFailed -> adaptiveContentColor(MaterialTheme.colorScheme.error)
                    note == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                },
                // Аналогично задачам: состояния «пока нет» и ошибки показываются целиком.
                maxLines = if (note == null || notesLoadFailed) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Preview(showBackground = true, locale = "ru", widthDp = 400)
@Composable
private fun ProductivityWidgetCardPreview() {
    VdvoemTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.padding(VdvoemSpacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
            ) {
                ProductivityWidgetCard(
                    tasks = listOf(SharedTask(id = "preview", title = "Купить продукты")),
                    notes = listOf(
                        Note(
                            id = "preview",
                            title = "Планы",
                            body = "Выбрать место для прогулки",
                            createdAt = 0,
                            updatedAt = 0
                        )
                    ),
                    onClick = {},
                    modifier = Modifier.fillMaxWidth()
                )
                ProductivityWidgetCard(
                    tasks = emptyList(),
                    notes = emptyList(),
                    onClick = {},
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** Плитка виджета: ширину задаёт сетка, высота растёт вместе с текстом. */
@Composable
private fun WidgetCard(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    caption: String? = null,
    highlight: Boolean = false
) {
    VdvoemCard(
        containerColor = if (highlight) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        modifier = modifier
            .fillMaxHeight()
            .heightIn(min = VdvoemSizes.minimumTouchTarget),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlight) {
                    adaptiveContentColor(MaterialTheme.colorScheme.onTertiaryContainer)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(VdvoemSizes.iconMd)
            )
            Spacer(modifier = Modifier.weight(1f))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = if (highlight) {
                    adaptiveContentColor(MaterialTheme.colorScheme.onTertiaryContainer)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(VdvoemSizes.iconSm)
            )
        }
        Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (highlight) {
                adaptiveContentColor(MaterialTheme.colorScheme.onTertiaryContainer)
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )

        if (value.isNotEmpty()) {
            Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Start,
                color = if (highlight) {
                    adaptiveContentColor(MaterialTheme.colorScheme.onTertiaryContainer)
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        }

        if (!caption.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = if (highlight) {
                    readableContentColor(
                        background = containerBackgroundColor(),
                        preferred = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.75f),
                        fallback = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Preview(showBackground = true, locale = "ru", widthDp = 360)
@Composable
private fun WidgetCardPreview() {
    VdvoemTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.padding(VdvoemSpacing.screenHorizontal)) {
                WidgetCard(
                    icon = Icons.Filled.Star,
                    title = stringResource(R.string.dashboard_tests_card),
                    value = stringResource(R.string.dashboard_tests_card_subtitle),
                    onClick = {}
                )
            }
        }
    }
}

@Preview(showBackground = true, locale = "ru", widthDp = 400, heightDp = 800)
@Composable
private fun DashboardScreenPreview() {
    VdvoemTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            DashboardScreen(
                modules = emptyList(),
                pair = Pair(
                    id = "preview",
                    nameA = "Александра",
                    nameB = "Константин",
                    sinceMillis = Dates.startOfDay(LocalDate.of(2024, 2, 14))
                ),
                events = emptyList(),
                eventCount = 0,
                wishCount = 0,
                giftCount = 0,
                widgets = listOf(
                    HomeWidget(id = "days", type = HomePreferences.WIDGET_TOGETHER),
                    HomeWidget(id = "modules", type = HomePreferences.WIDGET_MODULES),
                    HomeWidget(id = "countdown", type = HomePreferences.WIDGET_COUNTDOWN)
                ),
                lastPoke = null,
                today = LocalDate.of(2026, 12, 7),
                onWidgetsChange = {},
                onAddWidget = {},
                onSendPoke = {},
                onOpenModule = {},
                onOpenStore = {},
                onOpenWishes = {},
                onOpenGifts = {},
                onOpenQuizzes = {},
                onOpenCycle = {},
                onOpenPairEditor = {},
                onOpenCalendar = {}
            )
        }
    }
}

@Composable
private fun pairContentColor(alpha: Float): Color = readableContentColor(
    background = containerBackgroundColor(),
    preferred = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = alpha),
    fallback = MaterialTheme.colorScheme.onPrimaryContainer
)

private fun widgetAvailable(type: String, enabledRoutes: Set<String>): Boolean = when (type) {
    HomePreferences.WIDGET_EVENT -> "calendar" in enabledRoutes
    HomePreferences.WIDGET_WISHES, HomePreferences.WIDGET_GIFTS ->
        PresentsModule.ROUTE in enabledRoutes
    HomePreferences.WIDGET_TESTS -> "quizzes" in enabledRoutes
    HomePreferences.WIDGET_CYCLE -> "cycle" in enabledRoutes
    HomePreferences.WIDGET_PRODUCTIVITY -> "productivity" in enabledRoutes
    else -> true
}

private data class WidgetEntry(
    val id: String,
    val titleRes: StringResource,
    val descriptionRes: StringResource,
    val icon: ImageVector
)

private val widgetCatalog = listOf(
    WidgetEntry(
        HomePreferences.WIDGET_COUNTDOWN,
        R.string.widget_countdown_title,
        R.string.widget_countdown_description,
        Icons.Filled.DateRange
    ),
    WidgetEntry(
        HomePreferences.WIDGET_EVENT,
        R.string.widget_event_title,
        R.string.widget_event_description,
        Icons.Filled.DateRange
    ),
    WidgetEntry(
        HomePreferences.WIDGET_WISHES,
        R.string.dashboard_wishes_card,
        R.string.widget_wishes_description,
        Icons.Filled.Favorite
    ),
    WidgetEntry(
        HomePreferences.WIDGET_GIFTS,
        R.string.dashboard_gifts_card,
        R.string.widget_gifts_description,
        Icons.Filled.ShoppingCart
    ),
    WidgetEntry(
        HomePreferences.WIDGET_TESTS,
        R.string.dashboard_tests_card,
        R.string.widget_tests_description,
        Icons.Filled.Star
    ),
    WidgetEntry(
        HomePreferences.WIDGET_CYCLE,
        R.string.widget_cycle_title,
        R.string.widget_cycle_description,
        Icons.Filled.Favorite
    ),
    WidgetEntry(
        HomePreferences.WIDGET_MODULES,
        R.string.dashboard_modules_title,
        R.string.widget_modules_description,
        Icons.Filled.Star
    ),
    WidgetEntry(
        HomePreferences.WIDGET_PRODUCTIVITY,
        R.string.widget_productivity_title,
        R.string.widget_productivity_description,
        Icons.Filled.CheckCircle
    ),
    WidgetEntry(
        HomePreferences.WIDGET_TOGETHER,
        R.string.widget_together_title,
        R.string.widget_together_description,
        Icons.Filled.Favorite
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidgetPickerSheet(
    widgets: List<HomeWidget>,
    enabledRoutes: Set<String>,
    events: List<CalendarEvent>,
    pair: Pair?,
    onAdd: (String) -> Unit,
    onChange: (List<HomeWidget>) -> Unit,
    onConfigure: (String) -> Unit,
    onDismiss: () -> Unit
) {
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
                text = stringResource(R.string.widget_picker_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.widget_picker_text),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            widgets.forEachIndexed { index, widget ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.widthIn(min = VdvoemSizes.iconLg)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = widgetLabel(widget, events, pair),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = widgetDescription(widget.type),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.align(Alignment.End),
                        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
                    ) {
                        IconButton(
                            onClick = { onChange(widgets.toMutableList().apply { add(index - 1, removeAt(index)) }) },
                            enabled = index > 0
                        ) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.widget_move_up)) }
                        IconButton(
                            onClick = { onChange(widgets.toMutableList().apply { add(index + 1, removeAt(index)) }) },
                            enabled = index < widgets.lastIndex
                        ) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.widget_move_down)) }
                        IconButton(
                            onClick = { onConfigure(widget.id) },
                            enabled = widget.type == HomePreferences.WIDGET_COUNTDOWN
                        ) { Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.widget_configure)) }
                        IconButton(onClick = { onChange(widgets.filterNot { it.id == widget.id }) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.widget_remove))
                        }
                    }
                }
            }
            HorizontalDivider()
            Text(stringResource(R.string.widget_add_section), style = MaterialTheme.typography.titleMedium)
            widgetCatalog.forEach { entry ->
                val available = widgetAvailable(entry.id, enabledRoutes)
                if (available) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onAdd(entry.id) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(entry.icon, contentDescription = null, modifier = Modifier.size(VdvoemSizes.iconMd))
                        Spacer(modifier = Modifier.width(VdvoemSpacing.md))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(entry.titleRes), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(entry.descriptionRes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onAdd(entry.id) }) {
                            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.dashboard_widget_add))
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.size(VdvoemSpacing.sm))
            FilledTonalButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.widget_picker_done))
            }
        }
    }
}

@Composable
private fun widgetLabel(widget: HomeWidget, events: List<CalendarEvent>, pair: Pair?): String {
    if (widget.type != HomePreferences.WIDGET_COUNTDOWN) {
        val entry = widgetCatalog.firstOrNull { it.id == widget.type }
        return entry?.let { stringResource(it.titleRes) } ?: widget.type
    }
    return widget.config.title
        ?: when (widget.config.target) {
            CountdownConfig.TARGET_EVENT -> events.firstOrNull { it.id == widget.config.eventId }?.title
            CountdownConfig.TARGET_PAIR -> stringResource(R.string.countdown_target_pair)
            CountdownConfig.TARGET_BIRTHDAY_A -> pair?.nameA?.let { stringResource(R.string.countdown_target_birthday, it) }
            CountdownConfig.TARGET_BIRTHDAY_B -> pair?.nameB?.let { stringResource(R.string.countdown_target_birthday, it) }
            else -> stringResource(R.string.widget_countdown_title)
        }
        ?: stringResource(R.string.widget_countdown_title)
}

@Composable
private fun widgetDescription(type: String): String {
    val res = widgetCatalog.firstOrNull { it.id == type }?.descriptionRes
    return if (res != null) stringResource(res) else ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CountdownSettingsSheet(
    widget: HomeWidget,
    events: List<CalendarEvent>,
    pair: Pair?,
    onChange: (HomeWidget) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var config by remember(widget.id) { mutableStateOf(widget.config) }
    val customTitle = config.title.orEmpty()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VdvoemSpacing.screenHorizontal)
                .padding(bottom = VdvoemSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
        ) {
            Text(stringResource(R.string.countdown_settings_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.countdown_target_section), style = MaterialTheme.typography.titleMedium)
            RadioOption(
                label = stringResource(R.string.countdown_target_nearest),
                selected = config.target == CountdownConfig.TARGET_NEAREST,
                onClick = { config = config.copy(target = CountdownConfig.TARGET_NEAREST, eventId = null) }
            )
            events.forEach { event ->
                RadioOption(
                    label = event.title,
                    selected = config.target == CountdownConfig.TARGET_EVENT && config.eventId == event.id,
                    onClick = { config = config.copy(target = CountdownConfig.TARGET_EVENT, eventId = event.id) }
                )
            }
            HorizontalDivider()
            Text(stringResource(R.string.countdown_special_targets), style = MaterialTheme.typography.titleMedium)
            RadioOption(
                label = stringResource(R.string.countdown_target_pair),
                selected = config.target == CountdownConfig.TARGET_PAIR,
                enabled = pair != null,
                onClick = { config = config.copy(target = CountdownConfig.TARGET_PAIR, eventId = null) }
            )
            RadioOption(
                label = pair?.let { stringResource(R.string.countdown_target_birthday, it.nameA) }
                    ?: stringResource(R.string.countdown_target_birthday, "—"),
                selected = config.target == CountdownConfig.TARGET_BIRTHDAY_A,
                enabled = pair?.birthdayA != null,
                onClick = { config = config.copy(target = CountdownConfig.TARGET_BIRTHDAY_A, eventId = null) }
            )
            RadioOption(
                label = pair?.let { stringResource(R.string.countdown_target_birthday, it.nameB) }
                    ?: stringResource(R.string.countdown_target_birthday, "—"),
                selected = config.target == CountdownConfig.TARGET_BIRTHDAY_B,
                enabled = pair?.birthdayB != null,
                onClick = { config = config.copy(target = CountdownConfig.TARGET_BIRTHDAY_B, eventId = null) }
            )
            HorizontalDivider()
            Text(stringResource(R.string.countdown_direction_section), style = MaterialTheme.typography.titleMedium)
            RadioOption(
                label = stringResource(R.string.countdown_direction_until),
                selected = !config.isSince,
                onClick = { config = config.copy(direction = CountdownConfig.DIRECTION_UNTIL) }
            )
            RadioOption(
                label = stringResource(R.string.countdown_direction_since),
                selected = config.isSince,
                onClick = { config = config.copy(direction = CountdownConfig.DIRECTION_SINCE) }
            )
            OutlinedTextField(
                value = customTitle,
                onValueChange = { config = config.copy(title = it.takeIf(String::isNotBlank)) },
                label = { Text(stringResource(R.string.countdown_custom_title)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            val preview = resolveCountdown(config, events, pair)
            Text(
                text = preview?.let { result ->
                    val value = when {
                        result.days == 0L -> stringResource(R.string.dashboard_today)
                        config.isSince -> pluralStringResource(
                            R.plurals.dashboard_days_short,
                            result.days.absoluteValue.toInt(),
                            result.days.absoluteValue
                        )
                        result.days < 0L -> stringResource(R.string.countdown_preview_passed)
                        else -> pluralStringResource(
                            R.plurals.dashboard_days_short,
                            result.days.toInt(),
                            result.days
                        )
                    }
                    stringResource(R.string.countdown_preview, widgetLabel(widget.copy(config = config), events, pair), value, Dates.format(result.date))
                } ?: stringResource(R.string.dashboard_widget_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FilledTonalButton(
                onClick = { onChange(widget.copy(config = config)); onDismiss() },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.widget_picker_done)) }
            TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.widget_remove))
            }
        }
    }
}

@Composable
private fun RadioOption(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, enabled = enabled, onClick = onClick)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PokeDialog(
    syncReady: Boolean = true,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit,
    onOpenHistory: () -> Unit = {}
) {
    var text by remember { mutableStateOf("") }
    val quickMessages = listOf(
        stringResource(R.string.poke_quick_love),
        stringResource(R.string.poke_quick_miss),
        stringResource(R.string.poke_quick_hug),
        stringResource(R.string.poke_quick_thinking)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.poke_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                // Когда пара уже синхронизируется, обещание «увидит после синхронизации»
                // только путало: сердечко уходит сразу.
                if (!syncReady) {
                    Text(
                        text = stringResource(R.string.poke_dialog_text),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                quickMessages.forEach { message ->
                    OutlinedButton(
                        onClick = { text = message },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(message)
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.poke_field)) },
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = onOpenHistory,
                    modifier = Modifier.align(Alignment.Start)
                ) {
                    Text(stringResource(R.string.poke_history_title))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSend(text.trim()) },
                enabled = text.isNotBlank()
            ) {
                Text(stringResource(R.string.poke_send))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.pair_cancel))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PokeHistorySheet(
    pokes: List<Poke>,
    sentPokeIds: Set<String>,
    onDismiss: () -> Unit
) {
    val formatter = remember { { millis: Long -> Dates.format(Dates.toLocalDate(millis)) } }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VdvoemSpacing.screenHorizontal)
                .padding(bottom = VdvoemSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
        ) {
            Text(
                text = stringResource(R.string.poke_history_title),
                style = MaterialTheme.typography.titleLarge
            )
            if (pokes.isEmpty()) {
                Text(
                    text = stringResource(R.string.poke_history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
                ) {
                    pokes.forEach { poke ->
                        val mine = poke.id in sentPokeIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = VdvoemSpacing.xs),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = poke.text,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    text = "${if (mine) stringResource(R.string.poke_history_mine) else stringResource(R.string.poke_history_partner)} · " +
                                        formatter(poke.createdAt),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = null,
                                tint = adaptiveContentColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.size(VdvoemSizes.iconSm)
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(stringResource(R.string.connect_done))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairDialog(
    pair: Pair?,
    onDismiss: () -> Unit,
    onConfirm: (nameA: String, nameB: String, sinceMillis: Long, birthdayA: Long?, birthdayB: Long?) -> Unit
) {
    var nameA by rememberSaveable(pair?.id) { mutableStateOf(pair?.nameA.orEmpty()) }
    var nameB by rememberSaveable(pair?.id) { mutableStateOf(pair?.nameB.orEmpty()) }
    var sinceMillis by rememberSaveable(pair?.id) {
        mutableLongStateOf(pair?.sinceMillis ?: Dates.startOfDay(Dates.today()))
    }
    var birthdayA by rememberSaveable(pair?.id) { mutableStateOf(pair?.birthdayA) }
    var birthdayB by rememberSaveable(pair?.id) { mutableStateOf(pair?.birthdayB) }
    var pickerTarget by rememberSaveable(pair?.id) { mutableStateOf<Int?>(null) }
    val canSave = nameA.isNotBlank() && nameB.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pair_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
            ) {
                OutlinedTextField(
                    value = nameA,
                    onValueChange = { nameA = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.pair_field_you)) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = nameB,
                    onValueChange = { nameB = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.pair_field_partner)) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { pickerTarget = 0 },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(
                            R.string.pair_since_value,
                            Dates.format(Dates.toLocalDate(sinceMillis))
                        )
                    )
                }
                OutlinedButton(
                    onClick = { pickerTarget = 1 },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = birthdayA?.let {
                            stringResource(R.string.pair_birthday_a_value, Dates.format(Dates.toLocalDate(it)))
                        } ?: stringResource(R.string.pair_birthday_a)
                    )
                }
                OutlinedButton(
                    onClick = { pickerTarget = 2 },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = birthdayB?.let {
                            stringResource(R.string.pair_birthday_b_value, Dates.format(Dates.toLocalDate(it)))
                        } ?: stringResource(R.string.pair_birthday_b)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(nameA, nameB, sinceMillis, birthdayA, birthdayB) },
                enabled = canSave
            ) {
                Text(stringResource(R.string.pair_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.pair_cancel))
            }
        }
    )

    val picker = pickerTarget ?: return
    val initial = when (picker) {
        1 -> birthdayA
        2 -> birthdayB
        else -> sinceMillis
    }
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = Dates.toPickerMillis(
            initial ?: Dates.startOfDay(Dates.today())
        )
    )
    DatePickerDialog(
        onDismissRequest = { pickerTarget = null },
        confirmButton = {
            TextButton(
                onClick = {
                    pickerState.selectedDateMillis?.let { picked ->
                        val value = Dates.fromPickerMillis(picked)
                        when (picker) {
                            1 -> birthdayA = value
                            2 -> birthdayB = value
                            else -> sinceMillis = value
                        }
                    }
                    pickerTarget = null
                }
            ) {
                Text(stringResource(R.string.pair_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = { pickerTarget = null }) {
                Text(stringResource(R.string.pair_cancel))
            }
        }
    ) {
        DatePicker(
            state = pickerState,
            modifier = Modifier.verticalScroll(rememberScrollState())
        )
    }
}

@Preview(showBackground = true, locale = "ru", widthDp = 400, heightDp = 800)
@Preview(showBackground = true, locale = "ru", widthDp = 800, heightDp = 360)
@Composable
private fun PairDialogPreview() {
    VdvoemTheme {
        PairDialog(
            pair = Pair(
                id = "preview",
                nameA = "Александра",
                nameB = "Константин",
                sinceMillis = Dates.startOfDay(LocalDate.of(2024, 2, 14))
            ),
            onDismiss = {},
            onConfirm = { _, _, _, _, _ -> }
        )
    }
}
