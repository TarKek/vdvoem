package app.vdvoem.ui.pair

import app.vdvoem.core.sync.SyncException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertFalse

class ConnectPairLeaveTest {
    private val connected = ConnectState.Connected("https://example.org", "pair", "code", sinceMillis = 123L)

    @Test fun serverFailureReachesFormBeforeOrAfterSettingsEmission() = runTest {
        for (status in listOf(null, 500)) {
            val state = MutableStateFlow<ConnectState>(connected)
            state.leaveConnectedPair {
                state.leaveConnectedPair { throw AssertionError("duplicate leave") }
                if (status == 500) state.value = ConnectState.Form(connected.serverUrl, sinceMillis = 123L, busy = true)
                throw SyncException("offline", status)
            }
            val form = assertIs<ConnectState.Form>(state.value)
            assertEquals(LeaveFailure.Server, form.leaveFailure)
            assertEquals(connected.serverUrl, form.serverUrl)
            assertFalse(form.busy)
        }
    }

    @Test fun cleanupFailureAfterSettingsResetKeepsFormUsable() = runTest {
        val state = MutableStateFlow<ConnectState>(connected)
        val form = ConnectState.Form(connected.serverUrl, sinceMillis = 123L)
        state.leaveConnectedPair {
            state.value = form.copy(busy = true)
            error("Room")
        }
        assertEquals(form.copy(leaveFailure = LeaveFailure.Local), state.value)
    }

    @Test fun localFailureAllowsRetryAndCancellationPropagates() = runTest {
        val state = MutableStateFlow<ConnectState>(connected)
        state.leaveConnectedPair { error("Room") }
        assertEquals(connected.copy(leaveFailure = LeaveFailure.Local), state.value)
        assertFailsWith<CancellationException> { state.leaveConnectedPair { throw CancellationException() } }
        assertEquals(connected, state.value)
        state.leaveConnectedPair { }
        assertEquals(ConnectState.Form(connected.serverUrl, sinceMillis = 123L), state.value)
    }
}
