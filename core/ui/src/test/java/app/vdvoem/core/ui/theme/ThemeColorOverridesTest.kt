package app.vdvoem.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import app.vdvoem.core.domain.settings.ColorRole
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ThemeColorOverridesTest {
    private val schemes = listOf(VdvoemLightColors, VdvoemDarkColors)

    @Test
    fun `navigation background is independent of cards tiles and accents in both themes`() {
        schemes.forEach { base ->
            val overrides = mapOf(
                ColorRole.BOTTOM_NAVIGATION_BACKGROUND to 0xFF123456L,
                ColorRole.SURFACE_CONTAINER to 0xFF556677L,
                ColorRole.SURFACE_CONTAINER_LOW to 0xFF8899AAL,
                ColorRole.PRIMARY_CONTAINER to 0xFFAABBCCL
            )
            assertEquals(Color(0xFF123456L), base.bottomNavigationContainer(overrides))
            assertEquals(base.surfaceContainer, base.bottomNavigationContainer(overrides - ColorRole.BOTTOM_NAVIGATION_BACKGROUND))
            val expected = base.withOverrides(overrides - ColorRole.BOTTOM_NAVIGATION_BACKGROUND)
            val actual = base.withOverrides(overrides)
            assertEquals(expected.surfaceContainer, actual.surfaceContainer)
            assertEquals(expected.surfaceContainerLow, actual.surfaceContainerLow)
            assertEquals(expected.primaryContainer, actual.primaryContainer)
            assertEquals(expected.onPrimaryContainer, actual.onPrimaryContainer)
            assertEquals(expected.secondaryContainer, actual.secondaryContainer)
            assertEquals(expected.background, actual.background)
            assertEquals(expected.onSurface, actual.onSurface)
            assertEquals(expected.onSurfaceVariant, actual.onSurfaceVariant)
        }
    }

    @Test
    fun `light and dark navigation colors resolve separately with theme defaults`() {
        val light = mapOf(ColorRole.BOTTOM_NAVIGATION_BACKGROUND to 0xFFFFFFFFL)
        val dark = mapOf(ColorRole.BOTTOM_NAVIGATION_BACKGROUND to 0xFF000000L)
        assertEquals(Color.White, VdvoemLightColors.bottomNavigationContainer(light))
        assertEquals(Color.Black, VdvoemDarkColors.bottomNavigationContainer(dark))
        assertEquals(VdvoemLightColors.surfaceContainer, VdvoemLightColors.bottomNavigationContainer(emptyMap()))
        assertEquals(VdvoemDarkColors.surfaceContainer, VdvoemDarkColors.bottomNavigationContainer(emptyMap()))
    }

    @Test
    fun `empty overrides preserve the original scheme`() {
        schemes.forEach { assertSame(it, it.withOverrides(emptyMap())) }
    }

    @Test
    fun `both accent backgrounds keep exactly the selected colors`() {
        schemes.forEach { base ->
            val result = base.withOverrides(mapOf(
                ColorRole.PRIMARY_CONTAINER to 0xFFCC7733L,
                ColorRole.TERTIARY_CONTAINER to 0xFF66BB99L
            ))
            assertEquals(Color(0xFFCC7733L), result.primaryContainer)
            assertEquals(Color(0xFF66BB99L), result.tertiaryContainer)
            assertEquals(base.background, result.background)
            assertEquals(base.surfaceContainer, result.surfaceContainer)
            assertEquals(base.primary, result.primary)
            assertEquals(base.onSurface, result.onSurface)
        }
    }

    @Test
    fun `automatic text stays readable on dark light and intermediate accents in both themes`() {
        val backgrounds = listOf(0xFF000000L, 0xFFFFFFFFL, 0xFF808080L, 0xFF777777L, 0xFFCC7733L)
        schemes.forEach { base ->
            backgrounds.forEach { argb ->
                val result = base.withOverrides(mapOf(
                    ColorRole.PRIMARY_CONTAINER to argb,
                    ColorRole.TERTIARY_CONTAINER to argb
                ))
                assertTrue(contentContrast(result.onPrimaryContainer, result.primaryContainer) >= 4.5f)
                assertTrue(contentContrast(result.onTertiaryContainer, result.tertiaryContainer) >= 4.5f)
            }
        }
    }

    @Test
    fun `existing readable accent text is preserved`() {
        schemes.forEach { base ->
            val result = base.withOverrides(mapOf(
                ColorRole.PRIMARY_CONTAINER to if (base == VdvoemLightColors) 0xFFFFFFFFL else 0xFF000000L,
                ColorRole.TERTIARY_CONTAINER to if (base == VdvoemLightColors) 0xFFFFFFFFL else 0xFF000000L
            ))
            assertEquals(base.onPrimaryContainer, result.onPrimaryContainer)
            assertEquals(base.onTertiaryContainer, result.onTertiaryContainer)
        }
    }

    @Test
    fun `explicit text overrides win regardless of map order`() {
        val entries = listOf(
            ColorRole.PRIMARY_CONTAINER to 0xFF808080L,
            ColorRole.ON_PRIMARY_CONTAINER to 0xFF888888L,
            ColorRole.TERTIARY_CONTAINER to 0xFF777777L,
            ColorRole.ON_TERTIARY_CONTAINER to 0xFF999999L
        )
        schemes.forEach { base ->
            listOf(entries, entries.reversed()).forEach { ordered ->
                val result = base.withOverrides(ordered.toMap())
                assertEquals(Color(0xFF888888L), result.onPrimaryContainer)
                assertEquals(Color(0xFF999999L), result.onTertiaryContainer)
            }
        }
    }

    @Test
    fun `transparent accent uses final background regardless of override order`() {
        schemes.forEach { base ->
            listOf(0xFF000000L, 0xFFFFFFFFL).forEach { background ->
                val entries = listOf(
                    ColorRole.PRIMARY_CONTAINER to 0x44808080L,
                    ColorRole.TERTIARY_CONTAINER to 0x44808080L,
                    ColorRole.BACKGROUND to background
                )
                val result = base.withOverrides(entries.toMap())
                val reverse = base.withOverrides(entries.reversed().toMap())
                assertEquals(Color(0x44808080L), result.primaryContainer)
                assertTrue(contentContrast(result.onPrimaryContainer, result.primaryContainer.compositeOver(result.background)) >= 4.5f)
                assertTrue(contentContrast(result.onTertiaryContainer, result.tertiaryContainer.compositeOver(result.background)) >= 4.5f)
                assertEquals(result.onPrimaryContainer, reverse.onPrimaryContainer)
                assertEquals(result.onTertiaryContainer, reverse.onTertiaryContainer)
            }
        }
    }

    @Test
    fun `transparent app background uses base theme for accent contrast`() {
        schemes.forEach { base ->
            listOf(0x00000000L, 0x40000000L, 0x40FFFFFFL).forEach { background ->
                val entries = listOf(
                    ColorRole.BACKGROUND to background,
                    ColorRole.PRIMARY_CONTAINER to 0x80000000L,
                    ColorRole.TERTIARY_CONTAINER to 0x80000000L
                )
                listOf(entries, entries.reversed()).forEach { ordered ->
                    val result = base.withOverrides(ordered.toMap())
                    val opaqueBackground = result.background.compositeOver(base.background)
                    assertEquals(Color(background), result.background)
                    assertEquals(Color(0x80000000L), result.primaryContainer)
                    assertEquals(Color(0x80000000L), result.tertiaryContainer)
                    assertTrue(contentContrast(result.onPrimaryContainer, result.primaryContainer.compositeOver(opaqueBackground)) >= 4.5f)
                    assertTrue(contentContrast(result.onTertiaryContainer, result.tertiaryContainer.compositeOver(opaqueBackground)) >= 4.5f)
                }
            }
        }
    }

    @Test
    fun `other overrides do not change container text`() {
        schemes.forEach { base ->
            val result = base.withOverrides(mapOf(ColorRole.BACKGROUND to 0xFF808080L))
            assertEquals(base.onPrimaryContainer, result.onPrimaryContainer)
            assertEquals(base.onTertiaryContainer, result.onTertiaryContainer)
        }
    }

    @Test
    fun `secondary labels fall back to readable full opacity on middle gray`() {
        val background = Color(0xFF808080L)
        listOf(0.7f, 0.75f, 0.8f).forEach { alpha ->
            val selected = readableContentColor(background, Color.Black.copy(alpha = alpha), Color.Black)
            assertTrue(contentContrast(selected, background) >= 4.5f)
        }
    }
}
