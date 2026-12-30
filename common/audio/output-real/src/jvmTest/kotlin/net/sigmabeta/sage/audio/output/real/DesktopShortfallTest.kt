package net.sigmabeta.sage.audio.output.real

import net.sigmabeta.sage.audio.output.AudioRenderer
import java.io.OutputStream
import java.io.PrintStream
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.TimeUnit
import javax.sound.sampled.SourceDataLine
import kotlin.system.measureNanoTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

/**
 * Pins what the desktop output counts when its renderer runs short. The line is a stand-in and the
 * test hands the render thread each answer, so nothing here waits on real time or audio hardware.
 */
class DesktopShortfallTest {
    private val time = TestTimeSource()
    private val warnings = mutableListOf<String>()

    /** A permit for every time the render thread has called the renderer, which then waits in [answers]. */
    private val asked = Semaphore(0)

    /** What the renderer returns next. */
    private val answers = SynchronousQueue<Int>()

    private val renderer = AudioRenderer { _, _ ->
        time += BURST_MILLIS.milliseconds
        asked.release()
        answers.poll(DEADLINE_SECONDS, TimeUnit.SECONDS) ?: BURST
    }

    private var output = DesktopAudioOutput(SAMPLE_RATE, renderer, BURST).onAnInstantLine().also {
        it.warn = { message -> synchronized(warnings) { warnings += message } }
    }

    @AfterTest
    fun stop() {
        // The render thread may be waiting for an answer; one full burst lets it see the stop.
        val stopper = Thread { output.stop() }.apply { start() }
        while (stopper.isAlive) answers.offer(BURST, 1, TimeUnit.MILLISECONDS)
        asked.drainPermits()
    }

    @Test
    fun `short renders in steady playback raise the count and warn`() {
        start()
        render(BURST, times = PRIMING_BURSTS + 1)

        render(BURST - 25, times = 20)

        assertEquals(500L, output.streamFacts.shortfallFrames)
        assertEquals(1, warningCount(), "$warnings")
    }

    @Test
    fun `a renderer that always fills the buffer raises nothing`() {
        start()

        render(BURST, times = 500)

        assertEquals(0L, output.streamFacts.shortfallFrames)
        assertEquals(0, warningCount())
    }

    @Test
    fun `short renders while the line first fills are left out`() {
        start()

        render(BURST)
        render(0, times = PRIMING_BURSTS - 1)
        assertEquals(0L, output.streamFacts.shortfallFrames)

        render(BURST)
        render(BURST - 1)
        assertEquals(1L, output.streamFacts.shortfallFrames, "the line is full, so this one counts")
    }

    @Test
    fun `short renders after a flush and a resume are left out until the renderer catches up`() {
        start()
        render(BURST, times = PRIMING_BURSTS + 1)

        output.flush()
        render(0, times = PRIMING_BURSTS + 2)
        render(BURST)
        assertEquals(0L, output.streamFacts.shortfallFrames, "after a flush")

        output.pause()
        output.resume()
        render(0, times = 2)
        render(BURST)
        assertEquals(0L, output.streamFacts.shortfallFrames, "after a resume")

        render(BURST - 1)
        assertEquals(1L, output.streamFacts.shortfallFrames, "steady again")
    }

    @Test
    fun `the count belongs to the open stream and a restart counts from zero`() {
        start()
        render(BURST, times = PRIMING_BURSTS + 1)
        render(BURST - 10)
        assertEquals(10L, output.streamFacts.shortfallFrames)

        stop()
        assertEquals(0L, output.streamFacts.shortfallFrames)

        start()
        assertEquals(0L, output.streamFacts.shortfallFrames)
    }

    @Test
    fun `underruns are unknown on a line`() {
        start()

        assertNull(output.streamFacts.underrunFrames)
    }

    @Test
    fun `without a log the warning goes to stderr on the render thread`() {
        output = DesktopAudioOutput(SAMPLE_RATE, renderer, BURST).onAnInstantLine()

        val printed = recordingStderr { runShort() }

        val (line, thread) = printed.single()
        assertTrue(line.startsWith("sage-audio-output: $WARNING_START"), line)
        assertEquals(RENDER_THREAD_NAME, thread)
    }

    @Test
    fun `the log gets the warning on a thread that renders nothing`() {
        val heard = LinkedBlockingQueue<Pair<String, String>>()
        output = outputLoggingTo { heard += it to Thread.currentThread().name }

        val printed = recordingStderr {
            runShort()
            val (message, thread) = assertNotNull(heard.poll(DEADLINE_SECONDS, TimeUnit.SECONDS))
            assertTrue(message.startsWith(WARNING_START), message)
            assertNotEquals(RENDER_THREAD_NAME, thread)
        }

        assertTrue(heard.isEmpty(), "one warning per interval: $heard")
        assertTrue(printed.isEmpty(), "the log replaces stderr: $printed")
    }

    @Test
    fun `a blocked log holds up neither rendering nor a stop and a restart`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        output = outputLoggingTo {
            entered.countDown()
            release.await()
        }
        try {
            runShort()
            assertTrue(entered.await(DEADLINE_SECONDS, TimeUnit.SECONDS), "the log was called")

            render(BURST, times = PRIMING_BURSTS)
            val stopNanos = measureNanoTime { stop() }
            assertTrue(stopNanos < STOP_LIMIT_NANOS, "stop() took $stopNanos ns")

            start()
            render(BURST, times = PRIMING_BURSTS)
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `a log stuck on a full stderr holds up nothing when the next warning comes`() {
        val heard = LinkedBlockingQueue<String>()
        val release = CountDownLatch(1)
        val stderr = System.err
        // A plain PrintStream holds its lock while the write under it waits, as on a full pipe.
        System.setErr(PrintStream(OutputStreamThatWaitsFor(release), true))
        try {
            output = outputLoggingTo {
                heard += it
                System.err.println(it)
            }
            runShort()
            assertNotNull(heard.poll(DEADLINE_SECONDS, TimeUnit.SECONDS), "the log was called")

            // Past the interval between two warnings.
            render(BURST - 25, times = 110)
            val stopNanos = measureNanoTime { stop() }
            assertTrue(stopNanos < STOP_LIMIT_NANOS, "stop() took $stopNanos ns")
            start()
            render(BURST, times = PRIMING_BURSTS)
            assertTrue(heard.isEmpty(), "one warning at a time: $heard")

            release.countDown()
            val second = assertNotNull(heard.poll(DEADLINE_SECONDS, TimeUnit.SECONDS), "the warning that waited")
            assertTrue(second.startsWith(WARNING_START), second)
        } finally {
            release.countDown()
            System.setErr(stderr)
        }
    }

    private class OutputStreamThatWaitsFor(private val release: CountDownLatch) : OutputStream() {
        override fun write(b: Int) = release.await()
    }

    @Test
    fun `a throwing log ends neither the rendering nor the process`() {
        val uncaught = LinkedBlockingQueue<Throwable>()
        val handler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        try {
            val logThread = LinkedBlockingQueue<Thread>()
            output = outputLoggingTo {
                logThread += Thread.currentThread()
                error("log failure for the test")
            }

            val printed = recordingStderr {
                runShort()
                val thread = assertNotNull(logThread.poll(DEADLINE_SECONDS, TimeUnit.SECONDS))
                assertNotEquals(RENDER_THREAD_NAME, thread.name)
                thread.join(TimeUnit.SECONDS.toMillis(DEADLINE_SECONDS))
                render(BURST, times = PRIMING_BURSTS)
            }

            assertTrue("log failure for the test" in printed.single().first, "$printed")
            assertTrue(uncaught.isEmpty(), "$uncaught")
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(handler)
        }
    }

    private fun outputLoggingTo(log: (String) -> Unit) =
        DesktopAudioOutput(SAMPLE_RATE, renderer, BURST, log = log).onAnInstantLine()

    private fun DesktopAudioOutput.onAnInstantLine() = apply {
        lineForFormat = { instantLine() }
        timeSource = time
    }

    /** Starts, then runs short for long enough to warn once. */
    private fun runShort() {
        start()
        render(BURST, times = PRIMING_BURSTS + 1)
        render(BURST - 25, times = 20)
    }

    /** What [block] printed to stderr a line at a time, each with the name of the thread that printed it. */
    private fun recordingStderr(block: () -> Unit): List<Pair<String, String>> {
        val printed = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        val stderr = System.err
        System.setErr(
            object : PrintStream(stderr, true) {
                override fun println(x: String?) {
                    printed += x.orEmpty() to Thread.currentThread().name
                }
            },
        )
        try {
            block()
        } finally {
            System.setErr(stderr)
        }
        return printed.toList()
    }

    private fun start() {
        output.start()
        awaitAsked()
    }

    /**
     * Answers the next [times] renders with [written] frames. Returns once the render thread asks
     * again, so it has counted them all and now waits inside the renderer.
     */
    private fun render(written: Int, times: Int = 1) = repeat(times) {
        assertTrue(answers.offer(written, DEADLINE_SECONDS, TimeUnit.SECONDS), "the renderer took the answer")
        awaitAsked()
    }

    private fun awaitAsked() =
        assertTrue(asked.tryAcquire(DEADLINE_SECONDS, TimeUnit.SECONDS), "the renderer was called")

    private fun warningCount() = synchronized(warnings) { warnings.size }

    /** An open line that takes every write at once. */
    private fun instantLine(): SourceDataLine = Proxy.newProxyInstance(
        SourceDataLine::class.java.classLoader,
        arrayOf(SourceDataLine::class.java),
    ) { proxy, method, args ->
        when (method.name) {
            "open", "start", "stop", "flush", "close" -> null
            "isOpen" -> true
            "getLongFramePosition" -> 0L
            "getBufferSize" -> PRIMING_BURSTS * BURST * BYTES_PER_FRAME
            "write" -> args[2]
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args[0]
            "toString" -> "InstantLine"
            else -> throw UnsupportedOperationException("InstantLine does not support ${method.name}")
        }
    } as SourceDataLine

    private companion object {
        /** A frame is a millisecond, so a burst lasts 100 ms. */
        const val SAMPLE_RATE = 1_000
        const val BURST = 100
        const val BURST_MILLIS = 100
        const val PRIMING_BURSTS = 4
        const val BYTES_PER_FRAME = 2
        const val DEADLINE_SECONDS = 10L

        /** Under the two seconds a stop waits for a render thread that hangs. */
        const val STOP_LIMIT_NANOS = 1_500_000_000L
        const val RENDER_THREAD_NAME = "sage-audio-output"
        const val WARNING_START = "The renderer is not keeping up: "
    }
}
