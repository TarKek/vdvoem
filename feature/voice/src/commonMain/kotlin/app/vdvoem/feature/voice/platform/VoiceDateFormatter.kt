package app.vdvoem.feature.voice.platform

/** Только локализованная подпись даты; метаданные всегда хранят миллисекунды Unix. */
internal expect fun formatVoiceNoteTime(millis: Long): String
