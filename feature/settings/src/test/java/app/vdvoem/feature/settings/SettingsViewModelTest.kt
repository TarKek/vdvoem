package app.vdvoem.feature.settings

import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.settings.AppSettings
import app.vdvoem.core.domain.settings.AppSettingsRepository
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.domain.settings.ColorRole
import app.vdvoem.core.domain.settings.ThemeMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `latest appearance stays visible while an earlier save is pending`() = runTest(dispatcher) {
        val repository = FakeAppSettingsRepository()
        val firstSave = AppearanceSettings(
            lightColors = mapOf(ColorRole.BACKGROUND to 0xFFFF0000L)
        )
        val latestSave = firstSave.copy(
            lightColors = firstSave.lightColors + (ColorRole.SURFACE_CONTAINER to 0xFF00FF00L)
        )
        val firstSaveStarted = CompletableDeferred<Unit>()
        val allowFirstSave = CompletableDeferred<Unit>()
        repository.beforeAppearanceSave = { appearance ->
            if (appearance == firstSave) {
                firstSaveStarted.complete(Unit)
                allowFirstSave.await()
            }
        }

        val viewModel = SettingsViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.state.collect() }
        runCurrent()

        viewModel.setAppearance(firstSave)
        runCurrent()
        firstSaveStarted.await()

        viewModel.setAppearance(latestSave)
        runCurrent()
        assertEquals(latestSave, viewModel.state.value.appearance)

        allowFirstSave.complete(Unit)
        runCurrent()

        assertEquals(latestSave, repository.settingsState.value.appearance)
        assertEquals(latestSave, viewModel.state.value.appearance)
        viewModel.viewModelScope.cancel()
    }

    private class FakeAppSettingsRepository : AppSettingsRepository {
        val settingsState = MutableStateFlow(AppSettings())
        override val settings: Flow<AppSettings> = settingsState
        var beforeAppearanceSave: suspend (AppearanceSettings) -> Unit = {}

        override suspend fun setThemeMode(mode: ThemeMode) = Unit
        override suspend fun setDynamicColor(enabled: Boolean) = Unit

        override suspend fun setAppearance(appearance: AppearanceSettings) {
            beforeAppearanceSave(appearance)
            settingsState.value = settingsState.value.copy(appearance = appearance)
        }

        override suspend fun addColorToClipboard(argb: Long) = Unit
    }
}
