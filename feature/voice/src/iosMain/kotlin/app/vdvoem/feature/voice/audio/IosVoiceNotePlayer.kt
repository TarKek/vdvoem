@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.feature.voice.audio

import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.feature.voice.data.IosVoiceFiles
import app.vdvoem.feature.voice.data.iosVoiceError
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.AVFAudio.AVAudioPlayer
import platform.AVFAudio.AVAudioPlayerDelegateProtocol
import platform.Foundation.NSError
import platform.darwin.NSObject

actual fun createVoiceNotePlayer(context: PlatformContext): VoiceNotePlayer = IosVoiceNotePlayer(context)

internal class IosVoiceNotePlayer(context: PlatformContext) : VoiceNotePlayer {
    private val files = IosVoiceFiles(context)
    private val session = IosVoiceAudioSession()
    private var player: AVAudioPlayer? = null
    // delegate у AVAudioPlayer weak: обязательно удерживаем до завершения/остановки.
    private var delegate: PlayerDelegate? = null

    override fun play(filePath: String, onComplete: (Result<Unit>) -> Unit): Result<Unit> {
        stop()
        var created: AVAudioPlayer? = null
        return runCatching {
            check(files.hasAudio(filePath)) { "Recording file is missing" }
            session.activate(recording = false)
            val active = memScoped {
                val error = alloc<ObjCObjectVar<NSError?>>()
                error.value = null
                val result = AVAudioPlayer(files.url(filePath), error.ptr)
                if (error.value != null) throw iosVoiceError(error.value, "Create audio player")
                result
            }
            created = active
            val listener = PlayerDelegate { finished, result ->
                if (player === finished) {
                    player = null
                    finished.delegate = null
                    delegate = null
                    val deactivation = runCatching { session.deactivate() }
                    onComplete(if (result.isFailure) result else deactivation)
                }
            }
            delegate = listener
            active.delegate = listener
            check(active.prepareToPlay()) { "Could not prepare voice playback" }
            player = active
            check(active.play()) { "Could not start voice playback" }
        }.onFailure {
            created?.delegate = null
            created?.stop()
            player = null
            delegate = null
            runCatching { session.deactivate() }
        }
    }

    override fun stop() {
        val active = player
        player = null
        active?.delegate = null
        active?.stop()
        delegate = null
        runCatching { session.deactivate() }
    }
}

private class PlayerDelegate(
    private val complete: (AVAudioPlayer, Result<Unit>) -> Unit
) : NSObject(), AVAudioPlayerDelegateProtocol {
    override fun audioPlayerDidFinishPlaying(player: AVAudioPlayer, successfully: Boolean) {
        complete(
            player,
            if (successfully) Result.success(Unit)
            else Result.failure(IllegalStateException("Voice playback did not finish successfully"))
        )
    }

    override fun audioPlayerDecodeErrorDidOccur(player: AVAudioPlayer, error: NSError?) {
        complete(player, Result.failure(iosVoiceError(error, "Decode voice recording")))
    }
}
