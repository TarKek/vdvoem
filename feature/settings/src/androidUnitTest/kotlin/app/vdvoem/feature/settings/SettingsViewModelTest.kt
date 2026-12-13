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
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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
    fun `theme selection and both color palettes survive view model recreation`() = runTest(dispatcher) {
        val repository = FakeAppSettingsRepository()
        val lightColors = mapOf(
            ColorRole.BACKGROUND to 0xFFF8FF9EL,
            ColorRole.PRIMARY_CONTAINER to 0xFFCC7733L,
            ColorRole.TERTIARY_CONTAINER to 0xFF66BB99L
        )
        val darkColors = mapOf(
            ColorRole.BACKGROUND to 0xFF202980L,
            ColorRole.PRIMARY_CONTAINER to 0xFF112233L,
            ColorRole.TERTIARY_CONTAINER to 0xFF334455L
        )
        repository.settingsState.value = AppSettings(
            appearance = AppearanceSettings(lightColors = lightColors)
        )
        val viewModel = SettingsViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.state.collect() }
        runCurrent()

        viewModel.setThemeMode(ThemeMode.DARK)
        viewModel.updateAppearance { it.copy(monochromeControls = false) }
        viewModel.updateAppearance { it.copy(roundedBottomNavigation = false) }
        viewModel.updateAppearance { it.copy(modernDesign = false) }
        viewModel.updateAppearance {
            it.copy(darkColors = darkColors)
        }
        runCurrent()
        val expected = repository.settingsState.value
        assertEquals(ThemeMode.DARK, expected.themeMode)
        assertEquals(lightColors, expected.appearance.lightColors)
        assertEquals(darkColors, expected.appearance.darkColors)
        assertFalse(expected.appearance.monochromeControls)
        assertFalse(expected.appearance.roundedBottomNavigation)
        assertFalse(expected.appearance.modernDesign)
        viewModel.viewModelScope.cancel()

        val restored = SettingsViewModel(repository)
        backgroundScope.launch(dispatcher) { restored.state.collect() }
        runCurrent()
        assertEquals(expected, restored.state.value)

        restored.setThemeMode(ThemeMode.LIGHT)
        runCurrent()
        assertEquals(ThemeMode.LIGHT, repository.settingsState.value.themeMode)
        assertEquals(expected.appearance, repository.settingsState.value.appearance)
        restored.viewModelScope.cancel()
    }

    @Test
    fun `modern design remains independent from palettes and other settings`() = runTest(dispatcher) {
        val repository = FakeAppSettingsRepository()
        val original = AppSettings(
            themeMode = ThemeMode.DARK,
            dynamicColor = true,
            appearance = AppearanceSettings(
                lightColors = mapOf(ColorRole.BACKGROUND to 0xFFFFF8F8L),
                darkColors = mapOf(ColorRole.BACKGROUND to 0xFF101820L),
                monochromeControls = false,
                roundedBottomNavigation = false
            ),
            colorClipboard = listOf(0xFF6750A4L)
        )
        repository.settingsState.value = original
        val viewModel = SettingsViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.state.collect() }
        runCurrent()

        viewModel.updateAppearance { it.copy(modernDesign = false) }
        runCurrent()
        val disabled = original.copy(appearance = original.appearance.copy(modernDesign = false))
        assertEquals(disabled, repository.settingsState.value)

        viewModel.updateAppearance { it.copy(monochromeControls = true, roundedBottomNavigation = true) }
        runCurrent()
        val otherSettingsUpdated = disabled.copy(
            appearance = disabled.appearance.copy(monochromeControls = true, roundedBottomNavigation = true)
        )
        assertEquals(otherSettingsUpdated, repository.settingsState.value)

        viewModel.updateAppearance { it.copy(modernDesign = true) }
        runCurrent()
        assertEquals(
            otherSettingsUpdated.copy(appearance = otherSettingsUpdated.appearance.copy(modernDesign = true)),
            repository.settingsState.value
        )
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `resetting colors preserves disabled appearance flags and resetting all restores defaults`() = runTest(dispatcher) {
        val repository = FakeAppSettingsRepository()
        val saved = AppearanceSettings(
            lightColors = mapOf(ColorRole.BACKGROUND to 0xFFFFF8F8L),
            darkColors = mapOf(ColorRole.BACKGROUND to 0xFF101820L),
            monochromeControls = false,
            roundedBottomNavigation = false,
            modernDesign = false
        )
        repository.settingsState.value = AppSettings(appearance = saved)
        val viewModel = SettingsViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.state.collect() }
        runCurrent()

        viewModel.updateAppearance { it.copy(lightColors = emptyMap(), darkColors = emptyMap()) }
        runCurrent()
        assertEquals(
            saved.copy(lightColors = emptyMap(), darkColors = emptyMap()),
            repository.settingsState.value.appearance
        )
        assertFalse(repository.settingsState.value.appearance.modernDesign)

        viewModel.setAppearance(AppearanceSettings())
        runCurrent()
        assertEquals(AppearanceSettings(), repository.settingsState.value.appearance)
        assertTrue(repository.settingsState.value.appearance.modernDesign)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `coalesced external write does not block later appearance saves`() = runTest(dispatcher) {
        val repository = FakeAppSettingsRepository()
        val external = AppearanceSettings(darkColors = mapOf(ColorRole.BACKGROUND to 0xFF111111L))
        repository.afterAppearanceSave = { repository.settingsState.value = AppSettings(appearance = external) }
        val viewModel = SettingsViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.state.collect() }
        runCurrent()

        viewModel.setAppearance(AppearanceSettings(lightColors = mapOf(ColorRole.BACKGROUND to 0xFFFF0000L)))
        runCurrent()
        assertEquals(external, viewModel.state.value.appearance)

        repository.afterAppearanceSave = {}
        val next = external.copy(lightColors = mapOf(ColorRole.BACKGROUND to 0xFF00FF00L))
        viewModel.setAppearance(next)
        runCurrent()
        assertEquals(next, repository.settingsState.value.appearance)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `delayed snapshot does not overwrite a newer repository emission`() = runTest(dispatcher) {
        val backing = FakeAppSettingsRepository()
        val snapshotStarted = CompletableDeferred<Unit>()
        val allowSnapshot = CompletableDeferred<Unit>()
        var collections = 0
        val repository = object : AppSettingsRepository by backing {
            override val settings: Flow<AppSettings> = flow {
                if (collections++ == 0) {
                    emitAll(backing.settingsState)
                } else {
                    val snapshot = backing.settingsState.value
                    snapshotStarted.complete(Unit)
                    allowSnapshot.await()
                    emit(snapshot)
                }
            }
        }
        val viewModel = SettingsViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.state.collect() }
        runCurrent()

        viewModel.setAppearance(AppearanceSettings(lightColors = mapOf(ColorRole.BACKGROUND to 0xFFFF0000L)))
        runCurrent()
        snapshotStarted.await()
        val external = AppearanceSettings(darkColors = mapOf(ColorRole.BACKGROUND to 0xFF112233L))
        backing.settingsState.value = AppSettings(appearance = external)
        runCurrent()
        allowSnapshot.complete(Unit)
        runCurrent()
        assertEquals(external, viewModel.state.value.appearance)

        viewModel.updateAppearance { it.copy(spacingScale = 1.5f) }
        runCurrent()
        assertEquals(external.copy(spacingScale = 1.5f), backing.settingsState.value.appearance)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `consecutive appearance transforms preserve both edits before state is collected`() = runTest(dispatcher) {
        val repository = FakeAppSettingsRepository()
        val viewModel = SettingsViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.state.collect() }
        runCurrent()

        viewModel.updateAppearance { it.copy(lightColors = it.lightColors + (ColorRole.BACKGROUND to 0xFFFF0000L)) }
        viewModel.updateAppearance { it.copy(lightColors = it.lightColors + (ColorRole.SURFACE_CONTAINER to 0xFF00FF00L)) }
        runCurrent()

        assertEquals(2, repository.settingsState.value.appearance.lightColors.size)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `failed appearance save restores persisted value and later save succeeds`() = runTest(dispatcher) {
        val repository = FakeAppSettingsRepository()
        val viewModel = SettingsViewModel(repository)
        backgroundScope.launch(dispatcher) { viewModel.state.collect() }
        runCurrent()
        repository.beforeAppearanceSave = { throw IOException("Simulated storage failure") }

        viewModel.setAppearance(AppearanceSettings(lightColors = mapOf(ColorRole.BACKGROUND to 0xFFFF0000L)))
        runCurrent()
        assertEquals(AppearanceSettings(), viewModel.state.value.appearance)
        assertEquals(1L, viewModel.appearanceRollbackVersion.value)

        repository.beforeAppearanceSave = {}
        val next = AppearanceSettings(lightColors = mapOf(ColorRole.BACKGROUND to 0xFF00FF00L))
        viewModel.setAppearance(next)
        runCurrent()
        assertEquals(next, repository.settingsState.value.appearance)
        assertEquals(next, viewModel.state.value.appearance)
        viewModel.viewModelScope.cancel()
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
        val latestSaveStarted = CompletableDeferred<Unit>()
        val allowLatestSave = CompletableDeferred<Unit>()
        repository.beforeAppearanceSave = { appearance ->
            if (appearance == firstSave) {
                firstSaveStarted.complete(Unit)
                allowFirstSave.await()
            } else if (appearance == latestSave) {
                latestSaveStarted.complete(Unit)
                allowLatestSave.await()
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
        latestSaveStarted.await()
        assertEquals(latestSave, viewModel.state.value.appearance)
        assertFalse(allowLatestSave.isCompleted)
        allowLatestSave.complete(Unit)
        runCurrent()

        assertEquals(latestSave, repository.settingsState.value.appearance)
        assertEquals(latestSave, viewModel.state.value.appearance)
        viewModel.viewModelScope.cancel()
    }

    private class FakeAppSettingsRepository : AppSettingsRepository {
        val settingsState = MutableStateFlow(AppSettings())
        override val settings: Flow<AppSettings> = settingsState
        var beforeAppearanceSave: suspend (AppearanceSettings) -> Unit = {}
        var afterAppearanceSave: suspend () -> Unit = {}

        override suspend fun setThemeMode(mode: ThemeMode) {
            settingsState.value = settingsState.value.copy(themeMode = mode)
        }
        override suspend fun setDynamicColor(enabled: Boolean) = Unit

        override suspend fun setAppearance(appearance: AppearanceSettings) {
            beforeAppearanceSave(appearance)
            settingsState.value = settingsState.value.copy(appearance = appearance)
            afterAppearanceSave()
        }

        override suspend fun addColorToClipboard(argb: Long) = Unit
    }
}
