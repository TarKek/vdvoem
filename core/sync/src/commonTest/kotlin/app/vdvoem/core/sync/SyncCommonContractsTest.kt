package app.vdvoem.core.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncCommonContractsTest {
    @Test
    fun dtoCountsEveryEntityAndKeepsOpaqueCursor() {
        val changes = ChangesDto(
            pair = PairDto(id = "pair", updatedAt = 4),
            events = listOf(EventDto(id = "event", title = "x", dateMillis = 1, updatedAt = 8)),
            tasks = listOf(TaskDto(id = "task", title = "x", updatedAt = 6)),
            serverTime = 91
        )
        assertEquals(3, changes.size)
        assertEquals(8L, changes.maxUpdatedAt())
        assertEquals(91L, changes.serverTime)
    }

    @Test
    fun outboxOnlyAcknowledgesTheExactEntityVersion() {
        val ack = mapOf(syncAckKey("pair", "wish", "id") to 10L)
        assertFalse(isPendingVersion(ack, "pair", "wish", "id", 10))
        assertTrue(isPendingVersion(ack, "pair", "wish", "id", 11))
        assertTrue(isPendingVersion(ack, "other", "wish", "id", 10))
    }

    @Test
    fun lwwUsesUpdatedAtForTombstonesToo() {
        assertFalse(shouldApplyRemote(10, null, 10))
        assertFalse(shouldApplyRemote(10, 10, 9))
        assertTrue(shouldApplyRemote(10, 10, 11))
    }
}
