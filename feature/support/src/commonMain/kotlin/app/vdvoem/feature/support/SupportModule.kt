package app.vdvoem.feature.support

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.module.AppModule
import app.vdvoem.core.domain.module.ModuleCategory
import app.vdvoem.core.domain.module.ModuleManifest
import app.vdvoem.core.domain.module.ModuleScope
import app.vdvoem.feature.support.resources.*
import app.vdvoem.feature.support.resources.Res as R
import org.koin.compose.viewmodel.koinViewModel

class SupportModule : AppModule {
    override val manifest = ModuleManifest(
        id = "core.support",
        titleRes = R.string.support_title,
        shortTitleRes = R.string.support_short,
        descriptionRes = R.string.support_description,
        category = ModuleCategory.TOGETHER,
        order = 72,
        defaultEnabled = true,
        scope = ModuleScope.SHARED
    )
    override val route = "support"
    override val icon = Icons.Filled.VolunteerActivism

    @Composable
    override fun Screen(modifier: Modifier) {
        val model: SupportViewModel = koinViewModel()
        val state by model.state.collectAsStateWithLifecycle()
        SupportScreen(state, model::handle, modifier)
    }
}
