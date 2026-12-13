package net.sigmabeta.sage.pdf

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class OpenOnTest {
    private class Resource : AutoCloseable {
        @Volatile
        var closed = false

        override fun close() {
            closed = true
        }
    }

    @Test
    fun `what was opened is closed when the caller is cancelled as the open finishes`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val resource = Resource()
        var outcome: Throwable? = null
        runBlocking {
            val job = launch(Dispatchers.Default) {
                outcome = runCatching {
                    openOn(Dispatchers.IO) {
                        started.countDown()
                        check(release.await(WAIT_S, TimeUnit.SECONDS)) { "the open was never released" }
                        resource
                    }
                }.exceptionOrNull()
            }
            // Cancel while the open is still in flight, then let it finish: the cancellation is already
            // set when the open returns, so the caller sees it however the threads are scheduled.
            check(started.await(WAIT_S, TimeUnit.SECONDS)) { "the open never started" }
            job.cancel()
            release.countDown()
            job.join()
        }

        assertIs<CancellationException>(outcome)
        assertTrue(resource.closed, "the opened resource was closed, not lost")
    }

    @Test
    fun `an open that is not cancelled returns what it opened, still open`() = runBlocking {
        val resource = Resource()

        val result = openOn(Dispatchers.IO) { resource }

        assertEquals(resource, result)
        assertTrue(!resource.closed)
    }

    private companion object {
        const val WAIT_S = 10L
    }
}
