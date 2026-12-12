package app.vdvoem.feature.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals

class ColorMathTest {
    @Test
    fun primaryColorsAndGrayKeepTheirHsvCoordinates() {
        assertHsv(0xffff0000.toInt(), 0f, 1f, 1f)
        assertHsv(0xff00ff00.toInt(), 120f, 1f, 1f)
        assertHsv(0xff0000ff.toInt(), 240f, 1f, 1f)
        assertHsv(0xff000000.toInt(), 0f, 0f, 0f)
        assertHsv(0xff808080.toInt(), 0f, 0f, 128f / 255f)
    }

    @Test
    fun reopeningSavedColorPreservesArgbIncludingAlpha() {
        val samples = listOf(0xffd25c77, 0x80010203, 0x00000000, 0xffffffff, 0x4077dd22)
        samples.forEach { sample ->
            val original = Color(sample.toInt())
            val hsv = colorToHsv(original.toArgb())
            val restored = colorFromHsv(hsv[0], hsv[1], hsv[2]).copy(alpha = original.alpha)
            assertEquals(original.toArgb(), restored.toArgb())
        }
    }

    @Test
    fun bothEndsOfHueWheelProduceRed() {
        assertEquals(Color.Red.toArgb(), colorFromHsv(0f, 1f, 1f).toArgb())
        assertEquals(Color.Red.toArgb(), colorFromHsv(360f, 1f, 1f).toArgb())
    }

    private fun assertHsv(argb: Int, hue: Float, saturation: Float, brightness: Float) {
        val actual = colorToHsv(argb)
        assertEquals(hue, actual[0], 0.001f)
        assertEquals(saturation, actual[1], 0.001f)
        assertEquals(brightness, actual[2], 0.001f)
    }
}
