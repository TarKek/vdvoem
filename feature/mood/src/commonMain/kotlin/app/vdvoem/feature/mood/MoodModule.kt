package app.vdvoem.feature.mood

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SentimentSatisfiedAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.module.AppModule
import app.vdvoem.core.domain.module.ModuleCategory
import app.vdvoem.core.domain.module.ModuleManifest
import app.vdvoem.core.domain.module.ModuleScope
import app.vdvoem.feature.mood.resources.*
import app.vdvoem.feature.mood.resources.Res as R
import org.koin.compose.viewmodel.koinViewModel

class MoodModule : AppModule {
    override val manifest = ModuleManifest(
        id = "core.mood",
        titleRes = R.string.mood_module_title,
        shortTitleRes = R.string.mood_short_title,
        descriptionRes = R.string.mood_module_description,
        category = ModuleCategory.TOGETHER,
        order = 68,
        defaultEnabled = true,
        scope = ModuleScope.SHARED
    )
    override val route = "mood"
    override val icon = Icons.Filled.SentimentSatisfiedAlt

    @Composable
    override fun Screen(modifier: Modifier) {
        val vm: MoodViewModel = koinViewModel()
        val state by vm.state.collectAsStateWithLifecycle()
        MoodScreen(state, vm::mark, vm::edit, vm::delete, vm::reload, vm::clearError, modifier)
    }
}

@Composable
fun MoodHomeCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val vm: MoodViewModel = koinViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    MoodHomeContent(state, vm::mark, onOpen, vm::reload, modifier)
}
