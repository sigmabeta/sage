package net.sigmabeta.sage.audio.output.real

import net.sigmabeta.sage.audio.output.AudioRenderer
import java.lang.reflect.Proxy
import java.util.concurrent.Semaphore
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.TimeUnit
import javax.sound.sampled.SourceDataLine
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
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

    private val output = DesktopAudioOutput(
        sampleRate = SAMPLE_RATE,
        renderer = AudioRenderer { _, _ ->
            time += BURST_MILLIS.milliseconds
            asked.release()
            answers.poll(DEADLINE_SECONDS, TimeUnit.SECONDS) ?: BURST
        },
        framesPerBurst = BURST,
    ).also {
        it.lineForFormat = { instantLine() }
        it.timeSource = time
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
    }
}
