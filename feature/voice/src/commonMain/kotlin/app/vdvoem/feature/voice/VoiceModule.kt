package app.vdvoem.feature.voice

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.domain.module.AppModule
import app.vdvoem.core.domain.module.ModuleCategory
import app.vdvoem.core.domain.module.ModuleManifest
import app.vdvoem.core.domain.module.ModuleScope
import app.vdvoem.feature.voice.audio.VoiceNotePlayer
import app.vdvoem.feature.voice.audio.VoiceNoteRecorder
import app.vdvoem.feature.voice.audio.createVoiceNotePlayer
import app.vdvoem.feature.voice.audio.createVoiceNoteRecorder
import app.vdvoem.feature.voice.data.VoiceFiles
import app.vdvoem.feature.voice.data.VoiceNoteStore
import app.vdvoem.feature.voice.data.VoiceNotesRepository
import app.vdvoem.feature.voice.data.createVoiceFiles
import app.vdvoem.feature.voice.resources.*
import app.vdvoem.feature.voice.resources.Res as R
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/**
 * Модуль голосовых заметок.
 *
 * [ModuleScope.LOCAL]: аудио пишется на телефон и не синхронизируется с партнёром,
 * поэтому заметки живут только в приватном хранилище устройства.
 */
class VoiceModule : AppModule {
    override val manifest = ModuleManifest(
        id = "core.voice",
        titleRes = R.string.voice_module_title,
        descriptionRes = R.string.voice_module_description,
        category = ModuleCategory.PERSONAL,
        order = 75,
        defaultEnabled = true,
        scope = ModuleScope.LOCAL
    )

    override val route = "voice"
    override val icon: ImageVector = Icons.Filled.PlayArrow

    @Composable
    override fun Screen(modifier: Modifier) {
        val viewModel: VoiceViewModel = koinViewModel()
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
            if (viewModel.state.value.isRecording) viewModel.stopRecording()
        }
        DisposableEffect(viewModel) {
            onDispose { if (viewModel.state.value.isRecording) viewModel.stopRecording() }
        }
        val state by viewModel.state.collectAsStateWithLifecycle()
        VoiceScreen(
            state = state,
            onStartRecording = viewModel::startRecording,
            onStopRecording = viewModel::stopRecording,
            onTogglePlay = viewModel::togglePlay,
            onDeleteRequest = viewModel::requestDelete,
            onDeleteConfirm = viewModel::confirmDelete,
            onDeleteCancel = viewModel::cancelDelete,
            onDismissError = viewModel::dismissError,
            onMicrophonePermissionDenied = viewModel::microphonePermissionDenied,
            modifier = modifier
        )
    }
}

val voiceFeatureModule: Module = module {
    single { VoiceModule() }
    single<VoiceFiles> { createVoiceFiles(get<PlatformContext>()) }
    single { VoiceNoteStore(get<PlatformContext>(), get()) }
    single<VoiceNotesRepository> { get<VoiceNoteStore>() }
    factory<VoiceNoteRecorder> { createVoiceNoteRecorder(get<PlatformContext>()) }
    factory<VoiceNotePlayer> { createVoiceNotePlayer(get<PlatformContext>()) }
    viewModel { VoiceViewModel(store = get(), recorder = get(), player = get()) }
}
