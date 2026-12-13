package app.vdvoem.feature.voice.audio

import android.media.MediaPlayer
import android.util.Log
import app.vdvoem.core.data.platform.PlatformContext
import java.io.File

actual fun createVoiceNotePlayer(context: PlatformContext): VoiceNotePlayer = AndroidVoiceNotePlayer()

internal class AndroidVoiceNotePlayer : VoiceNotePlayer {
    private var player: MediaPlayer? = null

    override fun play(filePath: String, onComplete: (Result<Unit>) -> Unit): Result<Unit> {
        stop()
        var created: MediaPlayer? = null
        return runCatching {
            // В том числе принимаем старые абсолютные пути: переносить их при обновлении нельзя.
            val file = File(filePath)
            check(file.isFile) { "Recording file is missing" }
            val active = MediaPlayer()
            created = active
            active.setDataSource(file.absolutePath)
            active.setOnCompletionListener { finished ->
                if (player === finished) {
                    stop()
                    onComplete(Result.success(Unit))
                }
            }
            active.setOnErrorListener { failed, what, extra ->
                if (player === failed) {
                    val failure = IllegalStateException("MediaPlayer error $what/$extra")
                    Log.w(TAG, "Ошибка проигрывания голосовой заметки", failure)
                    stop()
                    onComplete(Result.failure(failure))
                }
                true
            }
            active.prepare()
            player = active
            active.start()
        }.onFailure { failure ->
            Log.w(TAG, "Не удалось проиграть голосовую заметку", failure)
            if (player === created) player = null
            runCatching { created?.release() }
        }
    }

    override fun stop() {
        val active = player
        player = null
        active?.setOnCompletionListener(null)
        active?.setOnErrorListener(null)
        runCatching { active?.stop() }
        runCatching { active?.release() }
    }

    private companion object {
        const val TAG = "Voice"
    }
}
