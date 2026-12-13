package app.vdvoem.feature.quizzes

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.module.AppModule
import app.vdvoem.core.domain.module.ModuleCategory
import app.vdvoem.core.domain.module.ModuleManifest
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.feature.quizzes.resources.*
import app.vdvoem.feature.quizzes.resources.Res as R
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

class QuizzesModule : AppModule {
    override val manifest = ModuleManifest(
        id = "core.quizzes",
        titleRes = R.string.quizzes_module_title,
        descriptionRes = R.string.quizzes_module_description,
        category = ModuleCategory.FUN,
        order = 50,
        defaultEnabled = true
    )

    override val route = "quizzes"
    override val icon: ImageVector = Icons.Filled.Star

    @Composable
    override fun Screen(modifier: Modifier) {
        val viewModel: QuizzesViewModel = koinViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        QuizzesScreen(
            state = state,
            onStart = viewModel::start,
            onPrevious = viewModel::previous,
            onSelectOption = viewModel::selectOption,
            onBack = viewModel::back,
            onNext = viewModel::next,
            onRetry = viewModel::retry,
            onClose = viewModel::close,
            modifier = modifier
        )
    }
}

val quizzesFeatureModule: Module = module {
    single { QuizResultStore(context = get<PlatformContext>()) }
    single { QuizzesModule() }
    viewModel { app.vdvoem.feature.quizzes.guess.GuessViewModel(get()) }
    viewModel { QuizzesViewModel(resultsStore = get(), scoreRepository = get(), entries = get()) }
}
