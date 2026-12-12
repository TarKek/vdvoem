package app.vdvoem.core.sync

/**
 * Short synchronous critical sections used by the non-suspending lifecycle API.
 * Platform implementations must release the lock when [withLock] throws.
 */
internal expect class SyncLock() {
    fun <T> withLock(block: () -> T): T
}
