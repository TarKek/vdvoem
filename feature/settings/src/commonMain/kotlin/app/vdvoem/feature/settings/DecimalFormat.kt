package app.vdvoem.feature.settings

import app.vdvoem.core.domain.platform.platformLocaleLanguage
import kotlin.math.abs
import kotlin.math.roundToInt

/** В редакторе межбуквенного интервала показываем ровно один знак после запятой. */
internal fun formatOneDecimal(value: Float): String {
    val tenths = (value * 10f).roundToInt()
    val magnitude = abs(tenths)
    val separator = if (platformLocaleLanguage() == "ru") "," else "."
    val sign = if (value < 0f) "-" else ""
    return "$sign${magnitude / 10}$separator${magnitude % 10}"
}
