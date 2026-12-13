package app.vdvoem.feature.voice.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import android.util.Log
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.feature.voice.data.AndroidVoiceFiles
import java.io.File

actual fun createVoiceNoteRecorder(context: PlatformContext): VoiceNoteRecorder =
    AndroidVoiceNoteRecorder(context.applicationContext)

/** Прежний AAC/MP4, битрейт и частота; только успешно завершённые файлы живут в filesDir. */
internal class AndroidVoiceNoteRecorder(private val context: Context) : VoiceNoteRecorder {
    private val files = AndroidVoiceFiles(context)
    private var recorder: MediaRecorder? = null
    private var tempFile: File? = null
    private var startedAt = 0L
    private var recordingFailure: Throwable? = null

    override val isRecording: Boolean get() = recorder != null

    override fun start(): Result<Unit> {
        if (isRecording) return Result.failure(IllegalStateException("Recording already started"))
        var createdFile: File? = null
        var createdRecorder: MediaRecorder? = null
        return runCatching {
            val file = File.createTempFile("voice_", ".m4a", context.cacheDir)
            createdFile = file
            val active = createRecorder()
            createdRecorder = active
            recordingFailure = null
            active.setOnErrorListener { _, what, extra ->
                recordingFailure = IllegalStateException("MediaRecorder error $what/$extra")
            }
            active.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(96_000)
                setAudioSamplingRate(44_100)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = active
            tempFile = file
            startedAt = SystemClock.elapsedRealtime()
        }.onFailure { failure ->
            Log.w(TAG, "Не удалось начать запись", failure)
            runCatching { createdRecorder?.release() }
            runCatching { createdFile?.delete() }
        }
    }

    override fun stop(): Result<Recording> {
        val active = recorder ?: return Result.failure(IllegalStateException("No active recording"))
        val file = tempFile
        val durationMs = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
        recorder = null
        tempFile = null
        return try {
            runCatching {
                // stop() также отвергает слишком короткую запись, как в Android до KMP.
                active.stop()
                recordingFailure?.let { throw it }
                check(file != null && file.isFile && file.length() > 0L) { "Recording is empty" }
                Recording(filePath = files.persist(file).absolutePath, durationMs = durationMs)
            }.onFailure { failure ->
                Log.w(TAG, "Не удалось завершить запись", failure)
                runCatching { file?.delete() }
            }
        } finally {
            recordingFailure = null
            runCatching { active.release() }
        }
    }

    override fun cancel() {
        val active = recorder
        recorder = null
        runCatching { active?.stop() }
        runCatching { active?.release() }
        runCatching { tempFile?.delete() }
        tempFile = null
        recordingFailure = null
    }

    @Suppress("DEPRECATION")
    private fun createRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()

    private companion object {
        const val TAG = "Voice"
    }
}
