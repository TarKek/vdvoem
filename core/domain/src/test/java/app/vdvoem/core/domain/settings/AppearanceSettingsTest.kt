package app.vdvoem.core.domain.settings

import kotlinx.serialization.json.Json
import org.junit.Test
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
    }

    @Test
    fun `default monochrome controls preserve compact JSON defaults`() {
        val json = Json.encodeToString(AppearanceSettings.serializer(), AppearanceSettings())

        assertEquals("{}", json)
        assertTrue(Json.decodeFromString(AppearanceSettings.serializer(), json).monochromeControls)
        assertTrue(Json.decodeFromString(AppearanceSettings.serializer(), json).roundedBottomNavigation)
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
}
