package app.vdvoem.feature.voice.audio

import app.vdvoem.core.data.platform.PlatformContext

/** Общему коду нужен только сохраняемый путь, а не системный файловый объект. */
data class Recording(val filePath: String, val durationMs: Long)

interface VoiceNoteRecorder {
    val isRecording: Boolean
    fun start(): Result<Unit>
    fun stop(): Result<Recording>
    fun cancel()
}

interface VoiceNotePlayer {
    /** Ошибки подготовки и асинхронного декодирования доходят до общего состояния. */
    fun play(filePath: String, onComplete: (Result<Unit>) -> Unit): Result<Unit>
    fun stop()
    fun release() = stop()
}

expect fun createVoiceNoteRecorder(context: PlatformContext): VoiceNoteRecorder
expect fun createVoiceNotePlayer(context: PlatformContext): VoiceNotePlayer
