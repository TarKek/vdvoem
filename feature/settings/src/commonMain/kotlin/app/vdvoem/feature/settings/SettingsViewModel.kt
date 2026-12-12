package app.vdvoem.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.domain.settings.AppSettings
import app.vdvoem.core.domain.settings.AppSettingsRepository
import app.vdvoem.core.domain.settings.ThemeMode
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SettingsViewModel(
    private val repository: AppSettingsRepository
) : ViewModel() {

    private val persistedState = MutableStateFlow(AppSettings())
    private var persistedEmissionVersion = 0L
    private val pendingAppearance = MutableStateFlow<AppearanceSettings?>(null)
    private val appearanceSaveMutex = Mutex()
    private var appearanceSaveVersion = 0L
    private val saveFailures = Channel<Unit>(Channel.BUFFERED)
    val saveErrors = saveFailures.receiveAsFlow()
    private val _appearanceRollbackVersion = MutableStateFlow(0L)
    val appearanceRollbackVersion: StateFlow<Long> = _appearanceRollbackVersion

    init {
        viewModelScope.launch {
            repository.settings.collect {
                persistedEmissionVersion++
                persistedState.value = it
            }
        }
    }

    val state: StateFlow<AppSettings> = combine(persistedState, pendingAppearance) { persisted, pending ->
        if (pending == null) persisted else persisted.copy(appearance = pending)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { repository.setDynamicColor(enabled) }
    }

    fun setAppearance(appearance: AppearanceSettings) {
        val version = ++appearanceSaveVersion
        pendingAppearance.value = appearance
        viewModelScope.launch {
            appearanceSaveMutex.withLock {
                try {
                    repository.setAppearance(appearance)
                    // Another editor can overwrite this value before Flow delivers it.
                    // Read the latest committed snapshot instead of waiting for an exact match.
                    val emissionVersion = persistedEmissionVersion
                    val snapshot = repository.settings.first()
                    if (emissionVersion == persistedEmissionVersion) {
                        persistedState.value = snapshot
                    }
                } catch (throwable: Exception) {
                    if (throwable is CancellationException) throw throwable
                    if (version == appearanceSaveVersion) {
                        _appearanceRollbackVersion.value++
                    }
                    saveFailures.trySend(Unit)
                } finally {
                    if (version == appearanceSaveVersion) {
                        pendingAppearance.value = null
                    }
                }
            }
        }
    }

    fun addColorToClipboard(argb: Long) {
        viewModelScope.launch {
            try {
                repository.addColorToClipboard(argb)
                } catch (throwable: Exception) {
                    if (throwable is CancellationException) throw throwable
                    saveFailures.trySend(Unit)
            }
        }
    }

    fun updateAppearance(transform: (AppearanceSettings) -> AppearanceSettings) {
        setAppearance(transform(pendingAppearance.value ?: persistedState.value.appearance))
    }
}
