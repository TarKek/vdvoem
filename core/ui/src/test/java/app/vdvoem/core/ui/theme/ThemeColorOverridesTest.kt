package app.vdvoem.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import app.vdvoem.core.domain.settings.ColorRole
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ThemeColorOverridesTest {
    private val schemes = listOf(VdvoemLightColors, VdvoemDarkColors)
    private val contentPairs = listOf(
        ContentPair(ColorRole.PRIMARY, ColorRole.ON_PRIMARY) { primary to onPrimary },
        ContentPair(ColorRole.SECONDARY, ColorRole.ON_SECONDARY) { secondary to onSecondary },
        ContentPair(ColorRole.TERTIARY, ColorRole.ON_TERTIARY) { tertiary to onTertiary },
        ContentPair(ColorRole.ERROR, ColorRole.ON_ERROR) { error to onError },
        ContentPair(ColorRole.PRIMARY_CONTAINER, ColorRole.ON_PRIMARY_CONTAINER) { primaryContainer to onPrimaryContainer },
        ContentPair(ColorRole.SECONDARY_CONTAINER, ColorRole.ON_SECONDARY_CONTAINER) { secondaryContainer to onSecondaryContainer },
        ContentPair(ColorRole.TERTIARY_CONTAINER, ColorRole.ON_TERTIARY_CONTAINER) { tertiaryContainer to onTertiaryContainer },
        ContentPair(ColorRole.ERROR_CONTAINER, ColorRole.ON_ERROR_CONTAINER) { errorContainer to onErrorContainer },
        ContentPair(ColorRole.INVERSE_SURFACE, ColorRole.INVERSE_ON_SURFACE) { inverseSurface to inverseOnSurface },
        ContentPair(ColorRole.BACKGROUND, ColorRole.ON_BACKGROUND) { background to onBackground },
        ContentPair(ColorRole.SURFACE, ColorRole.ON_SURFACE) { surface to onSurface },
        ContentPair(ColorRole.SURFACE_VARIANT, ColorRole.ON_SURFACE_VARIANT) { surfaceVariant to onSurfaceVariant }
    )

    private data class ContentPair(
        val backgroundRole: ColorRole,
        val contentRole: ColorRole,
        val colors: ColorScheme.() -> Pair<Color, Color>
    )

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
    fun `all content roles repair unreadable explicit colors regardless of map order`() {
        val backgrounds = listOf(
            0xFF000000L, 0xFFFFFFFFL, 0xFFFFFF00L, 0xFF00FFFFL,
            0xFF000080L, 0xFF800000L, 0xFF777777L
        )
        schemes.forEach { base ->
            contentPairs.forEach { pair ->
                backgrounds.forEach { argb ->
                    val entries = listOf(pair.backgroundRole to argb, pair.contentRole to argb)
                    val result = base.withOverrides(entries.toMap())
                    val (background, content) = pair.colors(result)

                    assertEquals(Color(argb), background)
                    assertTrue(contentContrast(content, background) >= 4.5f, "${pair.contentRole} on $background")
                    assertEquals(pair.colors(result), pair.colors(base.withOverrides(entries.reversed().toMap())))
                }
            }
        }
    }

    @Test
    fun `readable explicit hues and alpha are preserved on every paired background`() {
        val choices = listOf(0xFFFFFFFFL to 0xE6003366L, 0xFF000000L to 0xE6FFF0CCL)
        schemes.forEach { base ->
            contentPairs.forEach { pair ->
                choices.forEach { (background, content) ->
                    val entries = listOf(pair.backgroundRole to background, pair.contentRole to content)
                    listOf(entries, entries.reversed()).forEach { ordered ->
                        val result = base.withOverrides(ordered.toMap())
                        assertEquals(Color(content), pair.colors(result).second, pair.contentRole.name)
                    }
                }
            }
        }
    }

    @Test
    fun `all translucent paired backgrounds use the final app underlay regardless of map order`() {
        schemes.forEach { base ->
            contentPairs.forEach { pair ->
                listOf(0xFF000000L, 0xFFFFFFFFL).forEach { underlay ->
                    listOf(0x00000000L, 0x40000000L, 0x40FFFFFFL).forEach { layer ->
                        val entries = buildList {
                            if (pair.backgroundRole != ColorRole.BACKGROUND) add(ColorRole.BACKGROUND to underlay)
                            add(pair.backgroundRole to layer)
                            add(pair.contentRole to 0x00000000L)
                        }
                        val result = base.withOverrides(entries.toMap())
                        val (background, content) = pair.colors(result)
                        val opaqueBackground = if (pair.backgroundRole == ColorRole.BACKGROUND) {
                            background.compositeOver(base.background)
                        } else {
                            background.compositeOver(Color(underlay))
                        }

                        assertEquals(Color(layer), background)
                        assertTrue(contentContrast(content, opaqueBackground) >= 4.5f, pair.contentRole.name)
                        assertEquals(pair.colors(result), pair.colors(base.withOverrides(entries.reversed().toMap())))
                    }
                }
            }
        }
    }

    @Test
    fun `surface content follows surface rather than unrelated card containers`() {
        schemes.forEach { base ->
            val result = base.withOverrides(mapOf(
                ColorRole.SURFACE to 0xFFFFFFFFL,
                ColorRole.ON_SURFACE to 0xFF003366L,
                ColorRole.SURFACE_VARIANT to 0xFF000000L,
                ColorRole.ON_SURFACE_VARIANT to 0xFFFFF0CCL,
                ColorRole.SURFACE_CONTAINER to 0xFF000000L,
                ColorRole.SURFACE_CONTAINER_LOW to 0xFF000000L
            ))

            assertEquals(Color(0xFF003366L), result.onSurface)
            assertEquals(Color(0xFFFFF0CCL), result.onSurfaceVariant)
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
