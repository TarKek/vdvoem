package app.vdvoem.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.unit.dp
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.domain.settings.CornerRole
import app.vdvoem.core.domain.settings.TypeRole
import org.junit.Test
import kotlin.test.assertEquals

class DesignStyleTest {
    @Test
    fun `classic restores previous type sizes and modern keeps compact headings`() {
        val classic = appearanceTypography(AppearanceSettings(modernDesign = false))
        val modern = appearanceTypography(AppearanceSettings(modernDesign = true))

        assertEquals(listOf(36f, 32f, 28f, 24f, 22f), classic.headingSizes())
        assertEquals(listOf(32f, 28f, 26f, 22f, 20f), modern.headingSizes())
        assertEquals(listOf(44f, 40f, 36f, 32f, 28f), classic.headingLineHeights())
        assertEquals(listOf(38f, 34f, 32f, 28f, 26f), modern.headingLineHeights())
        assertEquals(Typography().bodyLarge.fontSize, classic.bodyLarge.fontSize)
        assertEquals(classic.bodyLarge, modern.bodyLarge)
    }

    @Test
    fun `font scale applies to both designs without changing their base hierarchy`() {
        listOf(false, true).forEach { modernDesign ->
            val appearance = AppearanceSettings(modernDesign = modernDesign)
            val base = appearanceTypography(appearance)
            val scaled = appearanceTypography(appearance.copy(fontScale = 1.25f))

            base.styles().zip(scaled.styles()).forEach { (original, actual) ->
                assertEquals(original.fontSize.value * 1.25f, actual.fontSize.value, 0.0001f)
                assertEquals(original.lineHeight.value * 1.25f, actual.lineHeight.value, 0.0001f)
            }
        }
    }

    @Test
    fun `explicit type sizes override either base design and take priority over font scale`() {
        listOf(false, true).forEach { modernDesign ->
            val appearance = AppearanceSettings(
                modernDesign = modernDesign,
                fontScale = 1.4f,
                typeSizes = mapOf(
                    TypeRole.DISPLAY_SMALL to 41f,
                    TypeRole.HEADLINE_LARGE to 23f,
                    TypeRole.BODY_LARGE to 19f
                )
            )
            val actual = appearanceTypography(appearance)
            val base = appearanceTypography(AppearanceSettings(modernDesign = modernDesign))

            assertEquals(41f, actual.displaySmall.fontSize.value)
            assertEquals(23f, actual.headlineLarge.fontSize.value)
            assertEquals(19f, actual.bodyLarge.fontSize.value)
            assertEquals(base.titleLarge.fontSize.value * 1.4f, actual.titleLarge.fontSize.value, 0.0001f)
            assertEquals(
                base.headlineLarge.lineHeight.value * 23f / base.headlineLarge.fontSize.value,
                actual.headlineLarge.lineHeight.value,
                0.0001f
            )
        }
    }

    @Test
    fun `classic restores previous corners and explicit corners override both designs`() {
        assertEquals(
            listOf(8, 12, 18, 24, 32).map { RoundedCornerShape(it.dp) },
            appearanceShapes(emptyMap(), modernDesign = false).allCorners()
        )
        assertEquals(
            listOf(8, 12, 14, 20, 28).map { RoundedCornerShape(it.dp) },
            appearanceShapes(emptyMap(), modernDesign = true).allCorners()
        )

        val corners = mapOf(
            CornerRole.EXTRA_SMALL to 2f,
            CornerRole.SMALL to 5f,
            CornerRole.MEDIUM to 11f,
            CornerRole.LARGE to 17f,
            CornerRole.EXTRA_LARGE to 25f
        )
        listOf(false, true).forEach { modernDesign ->
            assertEquals(
                listOf(2, 5, 11, 17, 25).map { RoundedCornerShape(it.dp) },
                appearanceShapes(corners, modernDesign).allCorners()
            )
            val partial = appearanceShapes(mapOf(CornerRole.MEDIUM to 7f), modernDesign)
            assertEquals(RoundedCornerShape(7.dp), partial.medium)
            assertEquals(RoundedCornerShape(if (modernDesign) 20.dp else 24.dp), partial.large)
        }
    }

    private fun Typography.headingSizes() = listOf(
        displaySmall, headlineLarge, headlineMedium, headlineSmall, titleLarge
    ).map { it.fontSize.value }

    private fun Typography.headingLineHeights() = listOf(
        displaySmall, headlineLarge, headlineMedium, headlineSmall, titleLarge
    ).map { it.lineHeight.value }

    private fun Typography.styles() = listOf(
        displayLarge, displayMedium, displaySmall,
        headlineLarge, headlineMedium, headlineSmall,
        titleLarge, titleMedium, titleSmall,
        bodyLarge, bodyMedium, bodySmall,
        labelLarge, labelMedium, labelSmall
    )

    private fun Shapes.allCorners() = listOf(extraSmall, small, medium, large, extraLarge)
}
