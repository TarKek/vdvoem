package app.vdvoem.core.domain.settings

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppearanceSettingsTest {

    @Test
    fun `separate light and dark color overrides survive JSON round trip`() {
        val original = AppearanceSettings(
            lightColors = mapOf(
                ColorRole.BACKGROUND to 0xFFFFF8F8L,
                ColorRole.ON_SURFACE to 0xFF22191BL,
                ColorRole.BOTTOM_NAVIGATION_BACKGROUND to 0xFFE0F0FFL
            ),
            darkColors = mapOf(
                ColorRole.BACKGROUND to 0xFF101820L,
                ColorRole.ON_SURFACE to 0xFFF3F6F8L,
                ColorRole.SURFACE_CONTAINER to 0xFF1B2834L,
                ColorRole.BOTTOM_NAVIGATION_BACKGROUND to 0xFF102030L
            )
        )
        val json = Json.encodeToString(AppearanceSettings.serializer(), original)

        assertEquals(original, Json.decodeFromString(AppearanceSettings.serializer(), json))
    }

    @Test
    fun `settings saved before independent navigation colors still load`() {
        val oldJson = """{"lightColors":{"SURFACE_CONTAINER":4294967295},"darkColors":{"SURFACE_CONTAINER_LOW":4278190080}}"""
        val decoded = Json.decodeFromString(AppearanceSettings.serializer(), oldJson)
        assertEquals(mapOf(ColorRole.SURFACE_CONTAINER to 0xFFFFFFFFL), decoded.lightColors)
        assertEquals(mapOf(ColorRole.SURFACE_CONTAINER_LOW to 0xFF000000L), decoded.darkColors)
        assertTrue(decoded.monochromeControls)
        assertTrue(decoded.roundedBottomNavigation)
        assertTrue(decoded.modernDesign)
    }

    @Test
    fun `default appearance flags preserve compact JSON defaults`() {
        val json = Json.encodeToString(AppearanceSettings.serializer(), AppearanceSettings())
        val decoded = Json.decodeFromString(AppearanceSettings.serializer(), json)

        assertEquals("{}", json)
        assertTrue(decoded.monochromeControls)
        assertTrue(decoded.roundedBottomNavigation)
        assertTrue(decoded.modernDesign)
    }

    @Test
    fun `disabled monochrome controls survive JSON round trip and preserve color overrides`() {
        val original = AppearanceSettings(
            lightColors = mapOf(
                ColorRole.PRIMARY to 0xFF6750A4L,
                ColorRole.ERROR to 0xFFBA1A1AL,
                ColorRole.BOTTOM_NAVIGATION_BACKGROUND to 0xFFE0F0FFL
            ),
            darkColors = mapOf(
                ColorRole.PRIMARY to 0xFFD0BCFFL,
                ColorRole.ERROR to 0xFFFFB4ABL,
                ColorRole.BOTTOM_NAVIGATION_BACKGROUND to 0xFF102030L
            )
        )
        val updated = original.copy(monochromeControls = false)
        val json = Json.encodeToString(AppearanceSettings.serializer(), updated)
        val decoded = Json.decodeFromString(AppearanceSettings.serializer(), json)

        assertFalse(decoded.monochromeControls)
        assertEquals(original.lightColors, decoded.lightColors)
        assertEquals(original.darkColors, decoded.darkColors)
        assertEquals(original, decoded.copy(monochromeControls = true))
    }

    @Test
    fun `square navigation survives JSON round trip without changing other appearance settings`() {
        val original = AppearanceSettings(
            lightColors = mapOf(ColorRole.BOTTOM_NAVIGATION_BACKGROUND to 0xFFE0F0FFL),
            darkColors = mapOf(ColorRole.BOTTOM_NAVIGATION_BACKGROUND to 0xFF102030L),
            corners = mapOf(CornerRole.EXTRA_LARGE to 40f),
            monochromeControls = false
        )
        val updated = original.copy(roundedBottomNavigation = false)
        val json = Json.encodeToString(AppearanceSettings.serializer(), updated)
        val decoded = Json.decodeFromString(AppearanceSettings.serializer(), json)

        assertFalse(decoded.roundedBottomNavigation)
        assertEquals(updated, decoded)
        assertEquals(original, decoded.copy(roundedBottomNavigation = true))
    }

    @Test
    fun `modern design survives JSON round trip without changing other appearance settings`() {
        val original = AppearanceSettings(
            lightColors = mapOf(ColorRole.BACKGROUND to 0xFFFFF8F8L),
            darkColors = mapOf(ColorRole.BACKGROUND to 0xFF101820L),
            corners = mapOf(CornerRole.EXTRA_LARGE to 40f),
            monochromeControls = false,
            roundedBottomNavigation = false
        )

        for (modernDesign in listOf(false, true)) {
            val updated = original.copy(modernDesign = modernDesign)
            val json = Json.encodeToString(AppearanceSettings.serializer(), updated)
            val decoded = Json.decodeFromString(AppearanceSettings.serializer(), json)

            assertEquals(updated, decoded)
            assertEquals(original, decoded.copy(modernDesign = true))
        }
    }

    @Test
    fun `saved liquid glass flag is ignored without resetting palettes or modern design`() {
        val json = Json { ignoreUnknownKeys = true }

        for (modernDesign in listOf(false, true)) {
            for (legacyGlass in listOf(false, true)) {
                val savedJson = """
                    {
                        "lightColors":{"BACKGROUND":4294965496},
                        "darkColors":{"BACKGROUND":4279244832},
                        "corners":{"EXTRA_LARGE":40.0},
                        "monochromeControls":false,
                        "roundedBottomNavigation":false,
                        "modernDesign":$modernDesign,
                        "liquidGlass":$legacyGlass
                    }
                """.trimIndent()
                val expected = AppearanceSettings(
                    lightColors = mapOf(ColorRole.BACKGROUND to 0xFFFFF8F8L),
                    darkColors = mapOf(ColorRole.BACKGROUND to 0xFF101820L),
                    corners = mapOf(CornerRole.EXTRA_LARGE to 40f),
                    monochromeControls = false,
                    roundedBottomNavigation = false,
                    modernDesign = modernDesign
                )

                assertEquals(expected, json.decodeFromString(AppearanceSettings.serializer(), savedJson))
            }
        }
    }
}
