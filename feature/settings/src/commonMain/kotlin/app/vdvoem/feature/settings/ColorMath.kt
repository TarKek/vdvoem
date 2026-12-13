package app.vdvoem.feature.settings

import androidx.compose.ui.graphics.Color

/** Те же HSV-координаты sRGB, что у Android Color; альфа редактируется отдельно. */
internal fun colorToHsv(argb: Int): FloatArray {
    val red = ((argb ushr 16) and 0xff).toFloat()
    val green = ((argb ushr 8) and 0xff).toFloat()
    val blue = (argb and 0xff).toFloat()
    val maximum = maxOf(red, green, blue)
    val minimum = minOf(red, green, blue)
    val delta = maximum - minimum
    val hue = when {
        delta == 0f -> 0f
        maximum == red -> 60f * ((green - blue) / delta)
        maximum == green -> 60f * ((blue - red) / delta + 2f)
        else -> 60f * ((red - green) / delta + 4f)
    }
    return floatArrayOf(
        if (hue < 0f) hue + 360f else hue,
        if (maximum == 0f) 0f else delta / maximum,
        maximum / 255f
    )
}

/** Общий HSV-конструктор Compose сохраняет тот же 8-битный sRGB результат. */
internal fun colorFromHsv(hue: Float, saturation: Float, brightness: Float): Color =
    Color.hsv(hue % 360f, saturation, brightness)
