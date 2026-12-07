package app.vdvoem.core.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ControlStyleTest {
    @Test
    fun `dark theme uses a black container and white content`() {
        val style = controlStyleFor(darkTheme = true, monochrome = true)

        assertEquals(Color.Black, style.container)
        assertEquals(Color.White, style.content)
    }

    @Test
    fun `light theme uses a white container and black content`() {
        val style = controlStyleFor(darkTheme = false, monochrome = true)

        assertEquals(Color.White, style.container)
        assertEquals(Color.Black, style.content)
    }

    @Test
    fun `monochrome flag is preserved without changing neutral colors in either theme`() {
        listOf(false, true).forEach { darkTheme ->
            val enabled = controlStyleFor(darkTheme = darkTheme, monochrome = true)
            val disabled = controlStyleFor(darkTheme = darkTheme, monochrome = false)

            assertTrue(enabled.monochrome)
            assertFalse(disabled.monochrome)
            assertEquals(enabled.container, disabled.container)
            assertEquals(enabled.content, disabled.content)
        }
    }
}
