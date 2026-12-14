package app.vdvoem.feature.timetable

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import app.vdvoem.core.ui.components.VdvoemFilterChip
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.feature.timetable.preparation.*
import app.vdvoem.feature.timetable.packing.*
import app.vdvoem.core.domain.time.plusDays
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.module.AppModule
import app.vdvoem.core.domain.module.ModuleCategory
import app.vdvoem.core.domain.module.ModuleManifest
import app.vdvoem.feature.timetable.resources.*
import app.vdvoem.feature.timetable.resources.Res as R
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

class TimetableModule : AppModule {
    override val manifest = ModuleManifest(
        id = "core.timetable",
        titleRes = R.string.timetable_module_title,
        descriptionRes = R.string.timetable_module_description,
        category = ModuleCategory.FUN,
        order = 55,
        defaultEnabled = true
    )

    override val route = "timetable"
    override val icon: ImageVector = Icons.Filled.DateRange

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Screen(modifier: Modifier) {
        val viewModel: TimetableViewModel = koinViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        val packing: PackingViewModel = koinViewModel()
        val packingState by packing.state.collectAsStateWithLifecycle()
        var showPacking by rememberSaveable { mutableStateOf(false) }
        val tomorrow = state.today.plusDays(1)
        if (showPacking) {
            PackingScreen(packing, packingState, tomorrow, state.lessons, modifier) { showPacking = false }
            return
        }
        var section by rememberSaveable { mutableStateOf(StudySection.LESSONS) }
        Column(modifier.fillMaxSize()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = VdvoemSpacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
            ) {
                StudySection.entries.forEach { tab ->
                    VdvoemFilterChip(selected = tab == section, onClick = { section = tab }, label = {
                        Text(stringResource(when (tab) {
                            StudySection.LESSONS -> R.string.study_lessons
                            StudySection.HOMEWORK -> R.string.study_homework
                            StudySection.PREPARATION -> R.string.study_preparation
                        }))
                    })
                }
            }
            when (section) {
                StudySection.LESSONS -> TimetableScreen(
                    state = state,
                    onAdd = { viewModel.addLesson() },
                    onEdit = viewModel::edit,
                    onDismiss = viewModel::dismiss,
                    onUpdate = viewModel::update,
                    onSave = viewModel::save,
                    onDelete = viewModel::delete,
                    onSelectDate = viewModel::selectDate,
                    onRefreshToday = viewModel::refreshToday,
                    packing = { PackingSummary(packingState, tomorrow) { packing.select(null); showPacking = true } },
                    modifier = Modifier.weight(1f)
                )
                StudySection.HOMEWORK -> HomeworkScreen(Modifier.weight(1f))
                StudySection.PREPARATION -> PreparationScreen(
                    subjects = state.lessons.map { it.subject }.distinct(),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

val timetableFeatureModule: Module = module {
    single { TimetableModule() }
    single { HomeworkRepository(get()) }
    single { PreparationRepository(get()) }
    single { PackingRepository(get()) }
    viewModel { PackingViewModel(get(), get()) }
    viewModel { PreparationViewModel(get(), get()) }
    viewModel { HomeworkViewModel(get(), get()) }
    viewModel { TimetableViewModel(repository = get(), pairRepository = get(), savedStateHandle = get()) }
}

private enum class StudySection { LESSONS, HOMEWORK, PREPARATION }
