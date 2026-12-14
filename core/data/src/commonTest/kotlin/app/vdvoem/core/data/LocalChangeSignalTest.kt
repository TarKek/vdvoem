package app.vdvoem.core.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LocalChangeSignalTest {
    @Test
    fun localEditDuringRemoteMergeStillRequestsSync() = runTest {
        var signals = 0
        val observer = launch(start = CoroutineStart.UNDISPATCHED) {
            LocalChangeSignal.changes.collect { signals++ }
        }
        val merging = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val sync = launch {
            LocalChangeSignal.muted {
                LocalChangeSignal.muted { LocalChangeSignal.notifyLocalWrite() }
                merging.complete(Unit)
                release.await()
                LocalChangeSignal.notifyLocalWrite()
            }
        }
        merging.await()
        LocalChangeSignal.notifyLocalWrite()
        release.complete(Unit)
        sync.join()
        testScheduler.runCurrent()
        observer.cancel()
        assertEquals(1, signals)
    }
}
