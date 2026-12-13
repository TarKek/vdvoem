package app.vdvoem.core.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SyncLockTest {
    @Test
    fun `lock is reentrant and returns the nested result`() {
        val lock = SyncLock()

        assertEquals("nested", lock.withLock { lock.withLock { "nested" } })
    }

    @Test
    fun `lock is released when critical section throws`() = runTest {
        val lock = SyncLock()
        assertFailsWith<IllegalStateException> {
            lock.withLock { error("failure") }
        }

        // Acquire from another thread: a reentrant lock could otherwise hide a missing unlock.
        val result = withContext(Dispatchers.Default) { lock.withLock { "reusable" } }
        assertEquals("reusable", result)
    }

    @Test
    fun `competing lifecycle updates remain serialized`() = runTest {
        val lock = SyncLock()
        val start = CompletableDeferred<Unit>()
        var updates = 0
        val workers = List(8) {
            launch(Dispatchers.Default) {
                start.await()
                repeat(10_000) {
                    lock.withLock {
                        val previous = updates
                        updates = previous + 1
                    }
                }
            }
        }

        start.complete(Unit)
        workers.forEach { it.join() }

        assertEquals(80_000, lock.withLock { updates })
    }
}
