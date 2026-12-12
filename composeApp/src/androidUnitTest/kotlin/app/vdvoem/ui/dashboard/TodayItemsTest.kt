package app.vdvoem.ui.dashboard

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TodayItemsTest {
    @Test
    fun `read failure is visible and the source is subscribed again`() = runBlocking {
        var attempts = 0
        val source = flow {
            attempts++
            emit(listOf(attempts))
            if (attempts == 1) error("temporary read failure")
        }

        val states = withTimeout(10_000L) { source.retryTodayItems().toList() }

        assertEquals(2, attempts)
        assertEquals(
            listOf(TodayItems(listOf(1)), TodayItems(emptyList(), true), TodayItems(listOf(2))),
            states
        )
    }

    @Test
    fun `cancellation is not reported as a read error or retried`() = runBlocking {
        var attempts = 0
        val source = flow<List<Int>> {
            attempts++
            throw CancellationException("screen closed")
        }

        assertFailsWith<CancellationException> { source.retryTodayItems().toList() }
        assertEquals(1, attempts)
    }
}
