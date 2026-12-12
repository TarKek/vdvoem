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
import platform.AVFAudio.AVAudioRecorder
import platform.AVFAudio.AVAudioRecorderDelegateProtocol
import platform.AVFAudio.AVEncoderBitRateKey
import platform.AVFAudio.AVFormatIDKey
import platform.AVFAudio.AVNumberOfChannelsKey
import platform.AVFAudio.AVSampleRateKey
import platform.CoreAudioTypes.kAudioFormatMPEG4AAC
import platform.Foundation.NSError
import platform.darwin.NSObject

actual fun createVoiceNoteRecorder(context: PlatformContext): VoiceNoteRecorder = IosVoiceNoteRecorder(context)

internal class IosVoiceNoteRecorder(context: PlatformContext) : VoiceNoteRecorder {
    private val files = IosVoiceFiles(context)
    private val session = IosVoiceAudioSession()
    private var recorder: AVAudioRecorder? = null
    // AVFoundation не удерживает delegate. Kotlin-ссылка живёт до stop/cancel.
    private var delegate: RecorderDelegate? = null
    private var filePath: String? = null

    override val isRecording: Boolean get() = recorder != null

    override fun start(): Result<Unit> {
        if (isRecording) return Result.failure(IllegalStateException("Recording already started"))
        var created: AVAudioRecorder? = null
        var path: String? = null
        return runCatching {
            session.activate(recording = true)
            val recordingPath = files.newRecordingPath()
            path = recordingPath
            val url = files.url(recordingPath)
            val settings = mapOf<Any?, Any>(
                AVFormatIDKey to kAudioFormatMPEG4AAC,
                AVSampleRateKey to 44_100.0,
                AVNumberOfChannelsKey to 1,
                AVEncoderBitRateKey to 96_000
            )
            val active = memScoped {
                val error = alloc<ObjCObjectVar<NSError?>>()
                error.value = null
                val result = AVAudioRecorder(url, settings, error.ptr)
                if (error.value != null) throw iosVoiceError(error.value, "Create audio recorder")
                result
            }
            created = active
            val listener = RecorderDelegate()
            delegate = listener
            active.delegate = listener
            check(active.prepareToRecord()) { "Could not prepare audio recorder" }
            check(active.record()) { "Could not start audio recorder" }
            recorder = active
            filePath = recordingPath
        }.onFailure {
            created?.delegate = null
            created?.stop()
            path?.let { runCatching { files.delete(it) } }
            recorder = null
            filePath = null
            delegate = null
            runCatching { session.deactivate() }
        }
    }

    override fun stop(): Result<Recording> {
        val active = recorder ?: return Result.failure(IllegalStateException("No active recording"))
        val path = filePath
        val listener = delegate
        val durationMs = (active.currentTime * 1_000.0).toLong().coerceAtLeast(0L)
        recorder = null
        filePath = null
        return try {
            runCatching {
                active.stop()
                listener?.failure?.let { throw it }
                session.deactivate()
                check(path != null && files.hasAudio(path) && durationMs > 0L) { "Recording is empty" }
                Recording(filePath = path, durationMs = durationMs)
            }.onFailure {
                path?.let { runCatching { files.delete(it) } }
                runCatching { session.deactivate() }
            }
        } finally {
            active.delegate = null
            delegate = null
        }
    }

    override fun cancel() {
        val active = recorder
        recorder = null
        active?.delegate = null
        active?.stop()
        filePath?.let { runCatching { files.delete(it) } }
        filePath = null
        delegate = null
        runCatching { session.deactivate() }
    }
}

private class RecorderDelegate : NSObject(), AVAudioRecorderDelegateProtocol {
    var failure: Exception? = null

    override fun audioRecorderEncodeErrorDidOccur(recorder: AVAudioRecorder, error: NSError?) {
        failure = iosVoiceError(error, "Encode voice recording")
    }

    override fun audioRecorderDidFinishRecording(recorder: AVAudioRecorder, successfully: Boolean) {
        if (!successfully && failure == null) failure = IllegalStateException("Voice recording was interrupted")
    }
}
