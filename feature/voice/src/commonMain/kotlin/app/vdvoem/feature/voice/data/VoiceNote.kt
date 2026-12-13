package app.vdvoem.feature.voice.data

/**
 * Голосовая заметка, записанная на телефоне.
 *
 * [filePath] — платформенный путь к приватному файлу: существующий абсолютный путь
 * на Android или путь относительно Application Support на iOS. Общий код хранит его
 * без преобразований; доступ к файлу есть только у этого устройства.
 */
data class VoiceNote(
    val id: String,
    val title: String,
    val filePath: String,
    val durationMs: Long,
    val createdAt: Long
) {
    val durationSeconds: Int
        get() = (durationMs.coerceAtLeast(0L) / 1000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}
