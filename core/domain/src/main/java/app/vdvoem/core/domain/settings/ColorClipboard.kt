package app.vdvoem.core.domain.settings

const val MAX_COLOR_CLIPBOARD_SIZE = 12
private const val ARGB_MASK = 0xFFFFFFFFL
private const val OPAQUE_ALPHA = 0xFF000000L

/** Adds an opaque ARGB swatch as the most recent item, without keeping duplicates. */
fun List<Long>.withRecentColor(argb: Long): List<Long> {
    val normalized = normalizeArgb(argb)
    return sequenceOf(normalized)
        .plus(asSequence().map(::normalizeArgb).filter { it != normalized }.distinct())
        .take(MAX_COLOR_CLIPBOARD_SIZE)
        .toList()
}

/** Sanitizes persisted swatches and preserves their newest-first order. */
fun List<Long>.normalizedColorClipboard(): List<Long> =
    asSequence()
        .map(::normalizeArgb)
        .distinct()
        .take(MAX_COLOR_CLIPBOARD_SIZE)
        .toList()

private fun normalizeArgb(argb: Long): Long =
    ((argb.toInt().toLong() and 0x00FFFFFFL) or OPAQUE_ALPHA) and ARGB_MASK
