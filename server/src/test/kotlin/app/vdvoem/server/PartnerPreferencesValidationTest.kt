package app.vdvoem.server

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

class PartnerPreferencesValidationTest {
    private val pairId = UUID.randomUUID().toString()
    private val ownerId = UUID.randomUUID().toString()
    private val card = PartnerPreferencesDto(UUID.randomUUID().toString(), pairId, ownerId, updatedAt = 1_000L)

    private fun validate(card: PartnerPreferencesDto, deviceId: String = ownerId) =
        validateSyncRequest(pairId, deviceId, ChangesDto(partnerPreferences = listOf(card)))

    @Test
    fun `old sync remains valid and missing preferences differ from explicit empty strings`() {
        val old = parsePushRequest("""{"changes":{"events":[]}}""")
        assertNotNull(old)
        assertTrue(old.changes.partnerPreferences.isEmpty())
        val current = parsePushRequest(
            """{"changes":{"partnerPreferences":[{"id":"${card.id}","pairId":"$pairId","ownerDeviceId":"$ownerId","updatedAt":1000}]}}"""
        )
        assertNotNull(current)
        val missing = current.changes.partnerPreferences.single()
        assertEquals(card, missing)
        assertNull(missing.shoeSize)
        assertNull(missing.dislikedTreats)
        assertNull(missing.dislikedFlowers)
        assertNull(missing.dislikedFragrances)
        assertNull(validate(missing))
        val cleared = parsePushRequest(
            """{"changes":{"partnerPreferences":[{
                "id":"${card.id}","pairId":"$pairId","ownerDeviceId":"$ownerId","updatedAt":1000,
                "sizes":"","shoeSize":"","treats":"","flowers":"","fragrances":"","avoid":"","note":"",
                "dislikedTreats":"","dislikedFlowers":"","dislikedFragrances":""
            }]}}"""
        )
        assertNotNull(cleared)
        val empty = card.copy(
            sizes = "", shoeSize = "", treats = "", flowers = "", fragrances = "", avoid = "", note = "",
            dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = ""
        )
        assertEquals(empty, cleared.changes.partnerPreferences.single())
        val wire = Json { encodeDefaults = true }.encodeToString(PartnerPreferencesDto.serializer(), empty)
        listOf(
            "sizes", "shoeSize", "treats", "flowers", "fragrances", "avoid", "note",
            "dislikedTreats", "dislikedFlowers", "dislikedFragrances"
        ).forEach { assertTrue(wire.contains("\"$it\":\"\""), it) }
        assertTrue(!wire.contains("preferenceKey"), "proof must never enter the changes payload")
    }

    @Test
    fun `all identity fields require full UUID and owner must match authenticated device`() {
        assertEquals("invalid entity id", validate(card.copy(id = "1-1-1-1-1")))
        assertEquals("invalid preferences pair id", validate(card.copy(pairId = "bad")))
        assertEquals("invalid preferences owner id", validate(card.copy(ownerDeviceId = "bad")))
        assertEquals("pair id mismatch", validate(card.copy(pairId = UUID.randomUUID().toString())))
        assertEquals("preferences owner mismatch", validate(card.copy(ownerDeviceId = UUID.randomUUID().toString())))
        assertEquals("device identity required for partner preferences", validate(card, deviceId = ""))
    }

    @Test
    fun `every text field accepts 4000 characters and rejects 4001 without truncating`() {
        val limit = "я".repeat(4_000)
        assertNull(validate(card.copy(
            sizes = limit, shoeSize = limit, treats = limit, flowers = limit, fragrances = limit, avoid = limit, note = limit,
            dislikedTreats = limit, dislikedFlowers = limit, dislikedFragrances = limit
        )))
        val long = limit + "!"
        listOf(
            card.copy(sizes = long), card.copy(shoeSize = long), card.copy(treats = long), card.copy(flowers = long),
            card.copy(fragrances = long), card.copy(avoid = long), card.copy(note = long),
            card.copy(dislikedTreats = long), card.copy(dislikedFlowers = long), card.copy(dislikedFragrances = long)
        ).forEach { assertEquals("preferences field too long", validate(it)) }
    }

    @Test
    fun `preferences validate timestamps tombstones versions and batch size`() {
        assertEquals("invalid updatedAt", validate(card.copy(updatedAt = -1L)))
        assertEquals("invalid updatedAt", validate(card.copy(updatedAt = Long.MAX_VALUE)))
        assertEquals("invalid preferences deletedAt", validate(card.copy(deletedAt = -1L)))
        assertEquals("invalid preferences deletedAt", validate(card.copy(deletedAt = card.updatedAt + 1)))
        assertEquals("invalid preferences version", validate(card.copy(version = 0)))
        assertEquals("too many changes", validateSyncRequest(
            pairId, ownerId, ChangesDto(partnerPreferences = List(5_001) { card })
        ))
    }
}
