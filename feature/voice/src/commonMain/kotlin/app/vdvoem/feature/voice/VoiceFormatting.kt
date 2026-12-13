package app.vdvoem.feature.voice

/** `m:ss` — для длительности заметки и таймера записи. */
internal fun formatDuration(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    return "${safe / 60}:${(safe % 60).toString().padStart(2, '0')}"
}
