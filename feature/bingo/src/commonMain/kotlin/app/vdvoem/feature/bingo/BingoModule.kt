package app.vdvoem.feature.bingo

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.module.*
import app.vdvoem.feature.bingo.resources.*
import org.koin.compose.viewmodel.koinViewModel

class BingoModule : AppModule {
    override val manifest = ModuleManifest(
        id = "core.bingo",
        titleRes = Res.string.bingo_module_title,
        shortTitleRes = Res.string.bingo_short_title,
        descriptionRes = Res.string.bingo_module_description,
        category = ModuleCategory.TOGETHER,
        order = 73,
        defaultEnabled = true,
        scope = ModuleScope.SHARED
    )
    override val route = "bingo"
    override val icon = Icons.Filled.GridOn

    @Composable
    override fun Screen(modifier: Modifier) {
        val vm: BingoViewModel = koinViewModel()
        val state by vm.state.collectAsStateWithLifecycle()
        BingoScreen(state, vm::create, vm::update, vm::reload, vm::clearError, modifier)
    }
}
