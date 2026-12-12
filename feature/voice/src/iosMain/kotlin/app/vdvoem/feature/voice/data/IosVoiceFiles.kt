@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.feature.voice.data

import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.appFilesDirectory
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL

actual fun createVoiceFiles(context: PlatformContext): VoiceFiles = IosVoiceFiles(context)

/** Сохраняем относительные пути: абсолютный sandbox-prefix меняется при обновлении iOS. */
internal class IosVoiceFiles(private val context: PlatformContext) : VoiceFiles {
    private val manager = NSFileManager.defaultManager

    fun newRecordingPath(): String = "${VoiceNoteStore.DIR_NAME}/voice_${currentTimeMillis()}_${randomUuid()}.m4a"

    fun url(filePath: String): NSURL {
        if (filePath.startsWith('/')) return NSURL.fileURLWithPath(filePath)
        require(filePath.startsWith("${VoiceNoteStore.DIR_NAME}/") &&
            filePath.split('/').none { it == ".." || it == "." }) { "Invalid voice path" }
        val base = NSURL.fileURLWithPath(appFilesDirectory(context))
        val directory = base.URLByAppendingPathComponent(VoiceNoteStore.DIR_NAME)
            ?: error("Could not resolve voice directory")
        checkIosVoiceOperation("Create voice directory") { error ->
            manager.createDirectoryAtURL(directory, withIntermediateDirectories = true, attributes = null, error = error)
        }
        return directory.URLByAppendingPathComponent(filePath.substringAfter('/'))
            ?: error("Could not resolve voice file")
    }

    fun hasAudio(filePath: String): Boolean {
        val path = url(filePath).path ?: return false
        if (!manager.fileExistsAtPath(path)) return false
        val contents = manager.contentsAtPath(path) ?: return false
        return contents.length.toLong() > 0L
    }

    override fun delete(filePath: String) {
        val fileUrl = url(filePath)
        val path = fileUrl.path ?: error("Could not resolve voice file")
        if (!manager.fileExistsAtPath(path)) return
        checkIosVoiceOperation("Delete voice recording") { error ->
            manager.removeItemAtURL(fileUrl, error)
        }
    }

}

internal fun iosVoiceError(error: NSError?, operation: String): Exception =
    IllegalStateException("$operation: ${error?.localizedDescription ?: "native operation failed"}")

internal fun checkIosVoiceOperation(
    operation: String,
    perform: (CPointer<ObjCObjectVar<NSError?>>) -> Boolean
) = memScoped {
    val error = alloc<ObjCObjectVar<NSError?>>()
    error.value = null
    if (!perform(error.ptr) || error.value != null) throw iosVoiceError(error.value, operation)
}
