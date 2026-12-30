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

/** Pins what the hand-off does with a log that returns, blocks or throws, and when no thread starts. */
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
    fun `a log that was busy gets the latest warning it missed and how many came before that`() {
        val release = CountDownLatch(1)
        val handOff = handOff { release.await() }
        try {
            handOff.warn("first")
            val (_, logThread) = logged.next()

            for (message in listOf("second", "third", "fourth")) handOff.warn(message)
            assertTrue(platformLogged.isEmpty(), "printed on the thread that warns: $platformLogged")
            assertTrue(logged.isEmpty(), "one warning at a time: $logged")

            release.countDown()
            assertEquals("fourth (Earlier warnings not passed on: 2.)", logged.next().first)
            logThread.join(DEADLINE_MILLIS)
            handOff.warn("fifth")
            assertEquals("fifth", logged.next().first)
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `a warning no thread could be started for waits for the next one`() {
        var isOutOfThreads = true
        val handOff = handOff(
            startThread = { if (isOutOfThreads) throw OutOfMemoryError("no threads, for the test") else it.start() },
        ) { }

        handOff.warn("first")
        assertTrue(platformLogged.isEmpty(), "printed on the thread that warns: $platformLogged")

        isOutOfThreads = false
        handOff.warn("second")
        assertEquals("second (Earlier warnings not passed on: 1.)", logged.next().first)
    }

    @Test
    fun `no warning is left behind or lost count of when they race the log`() {
        val handOff = handOff { }

        repeat(RACING_WARNINGS) { handOff.warn("$it") }

        var accountedFor = 0
        var last = ""
        while (accountedFor < RACING_WARNINGS) {
            last = logged.next().first
            accountedFor += 1 + (Regex("""passed on: (\d+)""").find(last)?.groupValues?.get(1)?.toInt() ?: 0)
        }
        assertEquals(RACING_WARNINGS, accountedFor)
        assertEquals("${RACING_WARNINGS - 1}", last.substringBefore(' '))
    }

    @Test
    fun `an exception that cannot even be printed does not escape`() {
        val uncaught = LinkedBlockingQueue<Throwable>()
        val handler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        try {
            val handOff = handOff { throw UnprintableException() }

            for (message in listOf("first", "second")) {
                handOff.warn(message)
                logged.next().second.join(DEADLINE_MILLIS)

                assertTrue(uncaught.isEmpty(), "$message: ${uncaught.map { it.javaClass }}")
                val (failure, _) = platformLogged.next()
                assertTrue(failure.startsWith(message) && "UnprintableException" in failure, failure)
            }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(handler)
        }
    }

    @Test
    fun `a platform log that throws too does not escape`() {
        val uncaught = LinkedBlockingQueue<Throwable>()
        val handler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        try {
            val handOff = WarningHandOff(
                log = {
                    logged += it to Thread.currentThread()
                    error("log failure for the test")
                },
                platformLog = { error("platform log failure for the test") },
            )

            handOff.warn("first")
            logged.next().second.join(DEADLINE_MILLIS)

            assertTrue(uncaught.isEmpty(), "$uncaught")
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(handler)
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

    private fun handOff(startThread: (Thread) -> Unit = Thread::start, log: () -> Unit) = WarningHandOff(
        log = {
            logged += it to Thread.currentThread()
            log()
        },
        platformLog = { platformLogged += it to Thread.currentThread() },
        startThread = startThread,
    )

    private class UnprintableException : RuntimeException() {
        override val message: String
            get() = error("no message, for the test")
    }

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
        const val RACING_WARNINGS = 5_000
    }
}
