package net.sigmabeta.sage.audio.output.real

import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Pins what the hand-off does with a log that returns, blocks or throws. */
class WarningHandOffTest {
    /** What each log was given, with the thread it was called on. */
    private val logged = LinkedBlockingQueue<Pair<String, Thread>>()
    private val platformLogged = LinkedBlockingQueue<Pair<String, Thread>>()

    @Test
    fun `every warning reaches a log that returns, on a daemon thread of normal priority`() {
        val handOff = handOff { }

        for (message in listOf("first", "second")) {
            warnFromARaisedThread(handOff, message)

            val (heard, thread) = logged.next()
            assertEquals(message, heard)
            assertTrue(thread.isDaemon)
            assertEquals(Thread.NORM_PRIORITY, thread.priority)
            thread.join(DEADLINE_MILLIS)
        }
        assertTrue(platformLogged.isEmpty(), "$platformLogged")
    }

    @Test
    fun `a warning that comes while the log is busy goes to the platform log at once`() {
        val release = CountDownLatch(1)
        val handOff = handOff { release.await() }
        try {
            handOff.warn("first")
            val (_, logThread) = logged.next()

            handOff.warn("second")

            val (message, thread) = platformLogged.next()
            assertTrue(message.startsWith("second"), message)
            assertSame(Thread.currentThread(), thread)

            release.countDown()
            logThread.join(DEADLINE_MILLIS)
            handOff.warn("third")
            assertEquals("third", logged.next().first)
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `what the log throws goes to the platform log and the next warning still reaches the log`() {
        val handOff = handOff { error("log failure for the test") }

        for (message in listOf("first", "second")) {
            handOff.warn(message)

            val (_, logThread) = logged.next()
            assertNotSame(Thread.currentThread(), logThread)
            val (failure, thread) = platformLogged.next()
            assertTrue(failure.startsWith(message), failure)
            assertTrue("log failure for the test" in failure, failure)
            assertSame(logThread, thread)
            logThread.join(DEADLINE_MILLIS)
        }
    }

    private fun handOff(log: () -> Unit) = WarningHandOff(
        log = {
            logged += it to Thread.currentThread()
            log()
        },
        platformLog = { platformLogged += it to Thread.currentThread() },
    )

    private fun warnFromARaisedThread(handOff: WarningHandOff, message: String) {
        val raised = Thread { handOff.warn(message) }
        raised.priority = Thread.MAX_PRIORITY
        raised.start()
        raised.join(DEADLINE_MILLIS)
    }

    private fun <T : Any> LinkedBlockingQueue<T>.next(): T =
        assertNotNull(poll(DEADLINE_MILLIS, TimeUnit.MILLISECONDS), "nothing logged in time")

    private companion object {
        const val DEADLINE_MILLIS = 10_000L
    }
}
