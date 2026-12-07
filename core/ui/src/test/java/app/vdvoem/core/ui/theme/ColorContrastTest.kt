package app.vdvoem.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ColorContrastTest {
    @Test
    fun `white and black backgrounds use opposite opaque content`() {
        assertEquals(Color.Black, contrastingContentColor(Color.White))
        assertEquals(Color.White, contrastingContentColor(Color.Black))
    }

    @Test
    fun `bright yellow and cyan use black while dark blue and red use white`() {
        listOf(Color.Yellow, Color.Cyan).forEach { background ->
            assertEquals(Color.Black, contrastingContentColor(background))
        }
        listOf(Color(0xFF000080L), Color(0xFF800000L)).forEach { background ->
            assertEquals(Color.White, contrastingContentColor(background))
        }
    }

    @Test
    fun `midtones choose the more legible neutral and meet normal text contrast`() {
        // These adjacent grays straddle the WCAG black-versus-white crossover.
        assertEquals(Color.White, contrastingContentColor(Color(0xFF757575L)))
        assertEquals(Color.Black, contrastingContentColor(Color(0xFF767676L)))

        listOf(0xFF757575L, 0xFF767676L, 0xFF808080L, 0xFFCC7733L).forEach { argb ->
            val background = Color(argb)
            val content = contrastingContentColor(background)
            val alternative = if (content == Color.Black) Color.White else Color.Black

            assertEquals(1f, content.alpha)
            assertTrue(contentContrast(content, background) >= 4.5f)
            assertTrue(contentContrast(content, background) >= contentContrast(alternative, background))
        }
    }

    @Test
    fun `translucent panel uses the actual underlay before choosing content`() {
        val panel = Color(0x40000000L)
        val overLight = panel.compositeOver(Color.White)
        val overDark = panel.compositeOver(Color.Black)

        assertEquals(Color.Black, contrastingContentColor(overLight))
        assertEquals(Color.White, contrastingContentColor(overDark))
        assertFailsWith<IllegalArgumentException> { contrastingContentColor(panel) }
    }

    @Test
    fun `automatic content keeps readable tint and its existing transparency fallback`() {
        val readableTint = Color(0xFF003366L)
        assertEquals(readableTint, automaticContainerContent(Color.White, readableTint))
        assertEquals(Color.White, automaticContainerContent(Color.Black, Color.Black))
        assertEquals(Color.Black, automaticContainerContent(Color(0x40000000L), Color.White))
    }
}
