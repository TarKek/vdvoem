package app.vdvoem.core.data.repository

import app.vdvoem.core.data.db.WishEntity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WishGiftConversionTest {
    private val wish = WishEntity("wish-1", "p", "Книга", "", 500L, "WANTED", 100L,
        surprise = true, ownerDeviceId = "author")

    @Test
    fun offlineConversionsMergeByUuidAndRetryDoesNothing() {
        val first = planConversion(wish, emptyList(), 50L)
        val gift = assertNotNull(first.gift)
        val reserved = assertNotNull(first.wish)
        assertEquals("bde27bcd-7f4f-55f7-9891-c01973a6bafb", gift.id)
        assertNotEquals(gift.id, giftIdForWish("wish-2"))
        assertEquals(gift.id, planConversion(wish, emptyList(), 150L).gift?.id)
        assertEquals(101L, gift.updatedAt)
        assertEquals(wish.copy(status = "RESERVED", updatedAt = 101L), reserved)
        assertEquals(wish.surprise, gift.surprise)
        assertEquals(wish.ownerDeviceId, gift.ownerDeviceId)
        assertEquals(WishGiftChanges(), planConversion(reserved, listOf(gift), 200L))
    }

    @Test
    fun legacyLinkPreventsDuplicateAndReconversionWinsOverTombstone() {
        val gift = assertNotNull(planConversion(wish, emptyList(), 10L).gift)
        val deleted = gift.copy(updatedAt = 300L, deletedAt = 300L)
        val old = gift.copy(id = "legacy", status = "BOUGHT")
        val existing = planConversion(wish, listOf(deleted, old), 20L)
        assertNull(existing.gift)
        assertEquals("RESERVED", existing.wish?.status)
        val retry = planConversion(wish, listOf(deleted), 20L)
        assertEquals(gift.copy(updatedAt = 301L), retry.gift)
        assertEquals(301L, retry.wish?.updatedAt)
    }

    @Test
    fun doneOrDeletedWishCannotBeReserved() {
        for (item in listOf(wish.copy(status = "DONE"), wish.copy(deletedAt = 100L))) {
            assertEquals(WishGiftChanges(), planConversion(item, emptyList(), 200L))
        }
    }
}
