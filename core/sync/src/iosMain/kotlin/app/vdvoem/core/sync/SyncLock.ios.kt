@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.core.sync

import platform.Foundation.NSRecursiveLock

internal actual class SyncLock actual constructor() {
    private val lock = NSRecursiveLock()

    actual fun <T> withLock(block: () -> T): T {
        lock.lock()
        return try {
            block()
        } finally {
            lock.unlock()
        }
    }
}
