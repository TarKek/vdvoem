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
                ColorRole.ON_SURFACE to 0xFF22191BL
            ),
            darkColors = mapOf(
                ColorRole.BACKGROUND to 0xFF101820L,
                ColorRole.ON_SURFACE to 0xFFF3F6F8L,
                ColorRole.SURFACE_CONTAINER to 0xFF1B2834L
            )
        )
        val json = Json.encodeToString(AppearanceSettings.serializer(), original)

        assertEquals(original, Json.decodeFromString(AppearanceSettings.serializer(), json))
    }

}
