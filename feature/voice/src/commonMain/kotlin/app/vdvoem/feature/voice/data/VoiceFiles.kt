package app.vdvoem.feature.voice.data

import app.vdvoem.core.data.platform.PlatformContext

interface VoiceFiles {
    /** Отсутствующий файл уже удалён; прочие ошибки не скрываются. */
    fun delete(filePath: String)
}

expect fun createVoiceFiles(context: PlatformContext): VoiceFiles
