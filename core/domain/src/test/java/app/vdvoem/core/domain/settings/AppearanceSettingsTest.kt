package app.vdvoem.core.domain.settings

import kotlinx.serialization.json.Json
import org.junit.Test
import kotlin.test.assertEquals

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
    }

}
