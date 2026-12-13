@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.feature.voice.audio

import app.vdvoem.feature.voice.data.checkIosVoiceOperation
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionCategoryRecord
import platform.AVFAudio.setActive

/** Не игнорируем NSError и false от AVAudioSession: вызывающий VM получит ошибку. */
internal class IosVoiceAudioSession {
    private val session = AVAudioSession.sharedInstance()
    private var active = false

    fun activate(recording: Boolean) {
        checkIosVoiceOperation("Configure audio session") { error ->
            session.setCategory(
                if (recording) AVAudioSessionCategoryRecord else AVAudioSessionCategoryPlayback,
                error = error
            )
        }
        checkIosVoiceOperation("Activate audio session") { error -> session.setActive(true, error = error) }
        active = true
    }

    fun deactivate() {
        if (!active) return
        checkIosVoiceOperation("Deactivate audio session") { error -> session.setActive(false, error = error) }
        active = false
    }
}
