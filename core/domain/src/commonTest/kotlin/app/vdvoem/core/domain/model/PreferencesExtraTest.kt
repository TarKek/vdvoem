package app.vdvoem.core.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PreferencesExtraTest {
    @Test
    fun `limit applies to each optional value independently and unlisted keys are rejected`() {
        val full = "я".repeat(4000)
        val fields = PreferenceFields(note = full, extra = PREFERENCE_EXTRA_KEYS.associateWith { full })
        assertTrue(fields.hasValidLengths())
        for (field in ExtraPreference.entries) {
            assertFalse(fields.withExtra(field, full + "!").hasValidLengths(), field.key)
            assertTrue(fields.withExtra(field, "").hasValidLengths())
        }
        for (key in listOf("", "note", "privateNote", "ringSize ", "RINGSIZE")) {
            assertFalse(PreferenceFields(extra = mapOf(key to "x")).hasValidLengths(), key)
        }
    }

    @Test
    fun `clearing a single size preserves old free text and the other sizes`() {
        val original = PreferenceFields(clothingSize = "M / 46", shoeSize = "39", extra = mapOf("otherSizes" to "S"))
        val edited = original.withExtra(ExtraPreference.RingSize, "16,5")
        assertEquals("16,5", edited.extra["ringSize"])
        assertEquals(original, edited.withExtra(ExtraPreference.RingSize, ""))
    }
}
