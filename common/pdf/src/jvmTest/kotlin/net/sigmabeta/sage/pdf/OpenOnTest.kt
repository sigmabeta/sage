package net.sigmabeta.sage.pdf

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class OpenOnTest {
    private class Resource : AutoCloseable {
        var closed = false

        override fun close() {
            closed = true
        }
    }

    /** Runs each block on [Dispatchers.IO] and counts down [ran] once it has run. */
    private class CountingDispatcher(val ran: CountDownLatch) : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            Dispatchers.IO.dispatch(context) {
                block.run()
                ran.countDown()
            }
        }
    }

    @Test
    fun `what was opened is closed when the caller is cancelled as the open finishes`() {
        val caller = Executors.newSingleThreadExecutor()
        try {
            val opened = CountDownLatch(1)
            val resource = Resource()
            var outcome: Throwable? = null
            runBlocking {
                val job = launch(caller.asCoroutineDispatcher()) {
                    outcome = runCatching { openOn(CountingDispatcher(opened)) { resource } }.exceptionOrNull()
                }
                // Hold the caller's thread until the open has run, then cancel before it can resume.
                caller.execute {
                    opened.await(WAIT_S, TimeUnit.SECONDS)
                    job.cancel()
                }
                job.join()
            }

            assertIs<CancellationException>(outcome)
            assertTrue(resource.closed, "the opened resource was closed, not lost")
        } finally {
            caller.shutdown()
        }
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
