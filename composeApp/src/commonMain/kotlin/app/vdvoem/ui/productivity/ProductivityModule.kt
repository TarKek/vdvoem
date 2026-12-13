package app.vdvoem.ui.productivity

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.resources.*
import app.vdvoem.resources.Res as R
import app.vdvoem.core.domain.model.SharedTask
import app.vdvoem.core.domain.module.AppModule
import app.vdvoem.core.domain.module.ModuleCategory
import app.vdvoem.core.domain.module.ModuleManifest
import app.vdvoem.core.domain.module.ModuleScope
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.components.VdvoemSegmentedButton as SegmentedButton
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.notes.NoteDraft
import app.vdvoem.feature.notes.NotesScreen
import app.vdvoem.feature.notes.NotesUiState
import app.vdvoem.feature.notes.NotesViewModel
import app.vdvoem.feature.notes.data.Note
import app.vdvoem.feature.tasks.TasksScreen
import app.vdvoem.feature.tasks.TaskDraft
import app.vdvoem.feature.tasks.TasksUiState
import app.vdvoem.feature.tasks.TasksViewModel
import org.koin.compose.viewmodel.koinViewModel
import kotlinx.datetime.LocalDate

/**
 * Единая точка входа к личным заметкам и общим делам.
 * Хранилища и ViewModel фич остаются независимыми: заметки не синхронизируются,
 * общие дела продолжают синхронизироваться средствами своего репозитория.
 */
class ProductivityModule : AppModule {
    override val manifest = ModuleManifest(
        id = ID,
        titleRes = R.string.productivity_title,
        descriptionRes = R.string.productivity_description,
        category = ModuleCategory.TOGETHER,
        order = 65,
        defaultEnabled = true,
        scope = ModuleScope.MIXED
    )

    override val route = ROUTE
    override val icon: ImageVector = Icons.Filled.CheckCircle

    @Composable
    override fun Screen(modifier: Modifier) {
        Screen(modifier, initialTab = ProductivityTab.TASKS)
    }

    @Composable
    internal fun Screen(modifier: Modifier, initialTab: ProductivityTab) {
        val notesViewModel: NotesViewModel = koinViewModel()
        val notesState by notesViewModel.state.collectAsStateWithLifecycle()
        val tasksViewModel: TasksViewModel = koinViewModel()
        val tasksState by tasksViewModel.state.collectAsStateWithLifecycle()

        ProductivityScreen(
            notesState = notesState,
            tasksState = tasksState,
            onAddNote = notesViewModel::addNote,
            onEditNote = notesViewModel::edit,
            onDismissNote = notesViewModel::dismiss,
            onUpdateNote = notesViewModel::update,
            onSaveNote = notesViewModel::save,
            onDeleteNoteRequest = notesViewModel::requestDelete,
            onDeleteNoteConfirm = notesViewModel::confirmDelete,
            onDeleteNoteCancel = notesViewModel::cancelDelete,
            onAddTask = tasksViewModel::addTask,
            onEditTask = tasksViewModel::edit,
            onToggleTask = tasksViewModel::toggleCompleted,
            onDismissTask = tasksViewModel::dismiss,
            onUpdateTask = tasksViewModel::update,
            onSaveTask = tasksViewModel::save,
            onDeleteTaskRequest = tasksViewModel::requestDelete,
            onDeleteTaskConfirm = tasksViewModel::confirmDelete,
            onDeleteTaskCancel = tasksViewModel::cancelDelete,
            onDismissTaskError = tasksViewModel::dismissError,
            modifier = modifier,
            initialTab = initialTab
        )
    }

    companion object {
        const val ID = "core.productivity"
        const val ROUTE = "productivity"
        const val LEGACY_NOTES_ROUTE = "notes"
        const val LEGACY_TASKS_ROUTE = "tasks"
        const val LEGACY_DIARY_ROUTE = "diary"
        const val LEGACY_NOTES_ID = "core.notes"
        const val LEGACY_TASKS_ID = "core.tasks"
        const val LEGACY_DIARY_ID = "core.diary"

        internal val LEGACY_ROUTES = setOf(LEGACY_NOTES_ROUTE, LEGACY_TASKS_ROUTE, LEGACY_DIARY_ROUTE)
        internal val LEGACY_IDS = setOf(LEGACY_NOTES_ID, LEGACY_TASKS_ID, LEGACY_DIARY_ID)
    }
}

internal enum class ProductivityTab { TASKS, NOTES }

internal fun productivityTabForRoute(route: String): ProductivityTab =
    if (route == ProductivityModule.LEGACY_NOTES_ROUTE) ProductivityTab.NOTES else ProductivityTab.TASKS

internal fun canonicalProductivityRoute(route: String): String =
    if (route in ProductivityModule.LEGACY_ROUTES) ProductivityModule.ROUTE else route

/** Старые вкладки заметок, дел и удалённого дневника ведут в объединённый раздел. */
internal fun canonicalizeProductivityRoutes(routes: List<String>): List<String> =
    canonicalizeAliases(
        values = routes,
        aliases = ProductivityModule.LEGACY_ROUTES,
        canonical = ProductivityModule.ROUTE
    )

internal fun canonicalizeProductivityIds(ids: List<String>): List<String> =
    canonicalizeAliases(
        values = ids,
        aliases = ProductivityModule.LEGACY_IDS,
        canonical = ProductivityModule.ID
    )

private fun canonicalizeAliases(
    values: List<String>,
    aliases: Set<String>,
    canonical: String
): List<String> {
    val group = aliases + canonical
    val counts = group.associateWith { value -> values.count { it == value } }
    // Разные старые и новые входы представляют один экран. Повторы одного входа
    // сохраняем по максимальному числу слотов, остальные модули не меняем.
    val mergedCount = counts.values.maxOrNull() ?: 0
    var emitted = 0
    return values.mapNotNull { value ->
        if (value !in group) {
            value
        } else if (emitted++ < mergedCount) {
            canonical
        } else {
            null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProductivityScreen(
    notesState: NotesUiState,
    tasksState: TasksUiState,
    onAddNote: () -> Unit,
    onEditNote: (Note) -> Unit,
    onDismissNote: () -> Unit,
    onUpdateNote: ((NoteDraft) -> NoteDraft) -> Unit,
    onSaveNote: () -> Unit,
    onDeleteNoteRequest: () -> Unit,
    onDeleteNoteConfirm: () -> Unit,
    onDeleteNoteCancel: () -> Unit,
    onAddTask: () -> Unit,
    onEditTask: (SharedTask) -> Unit,
    onToggleTask: (SharedTask) -> Unit,
    onDismissTask: () -> Unit,
    onUpdateTask: ((TaskDraft) -> TaskDraft) -> Unit,
    onSaveTask: () -> Unit,
    onDeleteTaskRequest: () -> Unit,
    onDeleteTaskConfirm: () -> Unit,
    onDeleteTaskCancel: () -> Unit,
    onDismissTaskError: () -> Unit,
    modifier: Modifier = Modifier,
    initialTab: ProductivityTab = ProductivityTab.TASKS
) {
    var selectedTab by rememberSaveable { mutableStateOf(initialTab) }
    val tabStateHolder = rememberSaveableStateHolder()

    Column(modifier = modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = VdvoemSpacing.screenHorizontal,
                    vertical = VdvoemSpacing.sm
                )
        ) {
            val titles = listOf(
                stringResource(R.string.productivity_tab_tasks),
                stringResource(R.string.productivity_tab_notes)
            )
            titles.forEachIndexed { index, title ->
                SegmentedButton(
                    selected = selectedTab.ordinal == index,
                    onClick = { selectedTab = ProductivityTab.entries[index] },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = titles.size),
                    icon = {}
                ) {
                    Text(title)
                }
            }
        }

        tabStateHolder.SaveableStateProvider(selectedTab.name) {
            when (selectedTab) {
                ProductivityTab.NOTES -> NotesScreen(
                    state = notesState,
                    onAdd = onAddNote,
                    onEdit = onEditNote,
                    onDismiss = onDismissNote,
                    onUpdate = onUpdateNote,
                    onSave = onSaveNote,
                    onDeleteRequest = onDeleteNoteRequest,
                    onDeleteConfirm = onDeleteNoteConfirm,
                    onDeleteCancel = onDeleteNoteCancel,
                    modifier = Modifier.weight(1f)
                )

                ProductivityTab.TASKS -> TasksScreen(
                    state = tasksState,
                    onAdd = onAddTask,
                    onEdit = onEditTask,
                    onToggle = onToggleTask,
                    onDismiss = onDismissTask,
                    onUpdate = onUpdateTask,
                    onSave = onSaveTask,
                    onDeleteRequest = onDeleteTaskRequest,
                    onDeleteConfirm = onDeleteTaskConfirm,
                    onDeleteCancel = onDeleteTaskCancel,
                    onDismissError = onDismissTaskError,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductivityTasksPreview() {
    VdvoemTheme {
        ProductivityScreen(
            notesState = NotesUiState(
                notes = listOf(Note(id = "preview", title = "Планы", body = "Выбрать место для прогулки", createdAt = 0, updatedAt = 0))
            ),
            tasksState = TasksUiState(
                tasks = listOf(
                    SharedTask(
                        id = "preview",
                        pairId = "preview",
                        title = "Купить продукты",
                        dueAt = Dates.startOfDay(Dates.today())
                    )
                ),
                isLoading = false
            ),
            onAddNote = {},
            onEditNote = {},
            onDismissNote = {},
            onUpdateNote = { it },
            onSaveNote = {},
            onDeleteNoteRequest = {},
            onDeleteNoteConfirm = {},
            onDeleteNoteCancel = {},
            onAddTask = {},
            onEditTask = {},
            onToggleTask = {},
            onDismissTask = {},
            onUpdateTask = { it },
            onSaveTask = {},
            onDeleteTaskRequest = {},
            onDeleteTaskConfirm = {},
            onDeleteTaskCancel = {},
            onDismissTaskError = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ProductivityNotesPreview() {
    VdvoemTheme {
        ProductivityScreen(
            notesState = NotesUiState(
                notes = listOf(Note(id = "preview", title = "Планы", body = "Выбрать место для прогулки", createdAt = 0, updatedAt = 0))
            ),
            tasksState = TasksUiState(isLoading = false),
            onAddNote = {},
            onEditNote = {},
            onDismissNote = {},
            onUpdateNote = { it },
            onSaveNote = {},
            onDeleteNoteRequest = {},
            onDeleteNoteConfirm = {},
            onDeleteNoteCancel = {},
            onAddTask = {},
            onEditTask = {},
            onToggleTask = {},
            onDismissTask = {},
            onUpdateTask = { it },
            onSaveTask = {},
            onDeleteTaskRequest = {},
            onDeleteTaskConfirm = {},
            onDeleteTaskCancel = {},
            onDismissTaskError = {},
            initialTab = ProductivityTab.NOTES
        )
    }
}
