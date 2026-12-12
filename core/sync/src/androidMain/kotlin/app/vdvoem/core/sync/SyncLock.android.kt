package app.vdvoem.core.sync

import java.util.concurrent.locks.ReentrantLock

internal actual class SyncLock actual constructor() {
    private val lock = ReentrantLock()

    actual fun <T> withLock(block: () -> T): T {
        lock.lock()
        return try {
            block()
        } finally {
            lock.unlock()
        }
    }
}
