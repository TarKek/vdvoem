package app.vdvoem.feature.voice.data

import android.content.Context
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import java.io.File
import java.io.IOException

actual fun createVoiceFiles(context: PlatformContext): VoiceFiles =
    AndroidVoiceFiles(context.applicationContext)

internal class AndroidVoiceFiles(private val context: Context) : VoiceFiles {
    override fun delete(filePath: String) {
        val file = File(filePath)
        if (file.exists() && !file.delete()) throw IOException("Could not delete voice recording")
    }

    fun persist(temp: File): File {
        val directory = File(context.filesDir, VoiceNoteStore.DIR_NAME)
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IOException("Could not create voice directory")
        }
        val target = File(directory, "voice_${currentTimeMillis()}_${randomUuid()}.m4a")
        if (temp.renameTo(target)) return target
        try {
            temp.copyTo(target, overwrite = false)
        } catch (failure: Exception) {
            target.delete()
            throw failure
        }
        temp.delete()
        return target
    }
}
