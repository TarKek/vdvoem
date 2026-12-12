package app.vdvoem.feature.settings

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.module.AppModule
import app.vdvoem.core.domain.module.ModuleCategory
import app.vdvoem.core.domain.module.ModuleManifest
import app.vdvoem.core.domain.settings.ThemeMode
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.feature.settings.resources.*
import app.vdvoem.feature.settings.resources.Res as R
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.dsl.module
import org.koin.core.module.dsl.viewModel

class SettingsModule : AppModule {
    override val manifest = ModuleManifest(
        id = ID,
        titleRes = R.string.settings_module_title,
        descriptionRes = R.string.settings_module_description,
        category = ModuleCategory.CORE,
        order = 95,
        defaultEnabled = true
    )

    override val route = "settings"
    override val icon = Icons.Filled.Settings

    @Composable
    override fun Screen(modifier: Modifier) {
        val viewModel: SettingsViewModel = koinViewModel()
        val snackbarHostState = remember { SnackbarHostState() }
        val saveFailedMessage = stringResource(R.string.appearance_save_failed)
        LaunchedEffect(viewModel, saveFailedMessage) {
            viewModel.saveErrors.collect {
                snackbarHostState.showSnackbar(saveFailedMessage)
            }
        }
        val state by viewModel.state.collectAsStateWithLifecycle()
        val rollbackVersion by viewModel.appearanceRollbackVersion.collectAsStateWithLifecycle()
        val initialDarkTheme = when (state.themeMode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        // Редактор оформления живёт внутри модуля: отдельный nav-маршрут не нужен.
        var editorOpen by rememberSaveable { mutableStateOf(false) }
        Box(modifier = modifier.fillMaxSize()) {
            if (editorOpen) {
                AppearanceEditorScreen(
                    appearance = state.appearance,
                    colorClipboard = state.colorClipboard,
                    onSaveColorToClipboard = viewModel::addColorToClipboard,
                    dynamicColor = state.dynamicColor,
                    onChange = viewModel::setAppearance,
                    onBack = { editorOpen = false },
                    initialDarkTheme = initialDarkTheme,
                    selectedDarkPalette = initialDarkTheme,
                    onSelectedDarkPaletteChange = { dark ->
                        viewModel.setThemeMode(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
                    },
                    appearanceRollbackVersion = rollbackVersion
                )
            } else {
                SettingsScreen(
                    state = state,
                    onThemeModeChange = viewModel::setThemeMode,
                    onDynamicColorChange = viewModel::setDynamicColor,
                    onOpenAppearanceEditor = { editorOpen = true }
                )
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(VdvoemSpacing.lg)
            )
        }
    }

    companion object {
        const val ID = "core.settings"
    }
}

val settingsFeatureModule = module {
    single { SettingsModule() }
    viewModel { SettingsViewModel(repository = get()) }
}
