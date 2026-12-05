package app.vdvoem.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.domain.settings.AppSettings
import app.vdvoem.core.domain.settings.AppSettingsRepository
import app.vdvoem.core.domain.settings.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SettingsViewModel(
    private val repository: AppSettingsRepository
) : ViewModel() {

    private val persistedState: StateFlow<AppSettings> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppSettings()
    )
    private val pendingAppearance = MutableStateFlow<AppearanceSettings?>(null)
    private val appearanceSaveMutex = Mutex()
    private var appearanceSaveVersion = 0L

    val state: StateFlow<AppSettings> = combine(persistedState, pendingAppearance) { persisted, pending ->
        if (pending == null) persisted else persisted.copy(appearance = pending)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    fun setThemeMode(mode: ThemeMode) {
        if (state.value.themeMode == mode) return
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        if (state.value.dynamicColor == enabled) return
        viewModelScope.launch { repository.setDynamicColor(enabled) }
    }

    fun setAppearance(appearance: AppearanceSettings) {
        val version = ++appearanceSaveVersion
        pendingAppearance.value = appearance
        viewModelScope.launch {
            appearanceSaveMutex.withLock {
                repository.setAppearance(appearance)
                persistedState.first { it.appearance == appearance }
                if (version == appearanceSaveVersion) {
                    pendingAppearance.value = null
                }
            }
        }
    }

    fun addColorToClipboard(argb: Long) {
        viewModelScope.launch { repository.addColorToClipboard(argb) }
    }

    fun updateAppearance(transform: (AppearanceSettings) -> AppearanceSettings) {
        setAppearance(transform(state.value.appearance))
    }
}
