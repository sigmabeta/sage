package net.sigmabeta.sage.audio.output.real

import net.sigmabeta.sage.audio.output.AudioOutputError
import java.io.PrintStream
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.sound.sampled.SourceDataLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pins that a failed stream which was stopped before it could report never reaches the listener set
 * for the next one. The line is a stand-in, so the test runs, and cannot skip, without audio hardware.
 */
class StaleStreamFailureTest {
    @Test
    fun `a stopped stream's late failure does not reach the next listener`() {
        val heardByOld = ConcurrentLinkedQueue<AudioOutputError>()
        val heardByNew = ConcurrentLinkedQueue<AudioOutputError>()
        val renders = AtomicInteger()
        val secondStreamRendered = CountDownLatch(1)
        val output = DesktopAudioOutput(
            sampleRate = 44_100,
            renderer = { _, frames ->
                if (renders.incrementAndGet() == 1) error("renderer failure for the test")
                secondStreamRendered.countDown()
                frames
            },
        )
        output.lineForFormat = { fakeLine() }
        output.setErrorListener { heardByOld += it }

        val originalErr = System.err
        val held = HoldingPrintStream(originalErr)
        System.setErr(held)
        try {
            output.start()
            // The failing thread has seen its stream running and is now held while it logs.
            assertTrue(held.reached.await(DEADLINE_SECONDS, TimeUnit.SECONDS), "the failure was logged")

            output.stop() // the join times out: the render thread is held
            output.setErrorListener { heardByNew += it }
            held.release.countDown()
            output.start() // waits for the old render thread to end, so it has reported by now if it will

            assertTrue(secondStreamRendered.await(DEADLINE_SECONDS, TimeUnit.SECONDS), "the next stream plays")
            assertEquals(emptyList(), heardByNew.toList(), "the new listener heard the old stream's failure")
            assertEquals(emptyList(), heardByOld.toList(), "a stopped stream reports to nobody")
        } finally {
            held.release.countDown()
            System.setErr(originalErr)
            output.stop()
        }
    }

    /** Holds the render thread that logs a failure until [release]; everything is still printed. */
    private class HoldingPrintStream(delegate: PrintStream) : PrintStream(delegate, true) {
        val reached = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun println(x: String?) {
            super.println(x)
            if (x.orEmpty().contains("the render thread stopped feeding the line")) {
                reached.countDown()
                release.await()
            }
        }
    }

    /** An open line that takes every write after a short wait and plays nothing. */
    private fun fakeLine(): SourceDataLine = Proxy.newProxyInstance(
        SourceDataLine::class.java.classLoader,
        arrayOf(SourceDataLine::class.java),
    ) { proxy, method, args ->
        when (method.name) {
            "open", "start", "stop", "flush", "close" -> null

            "isOpen" -> true

            "getLongFramePosition" -> 0L

            "getBufferSize" -> LINE_BUFFER_BYTES

            "write" -> {
                Thread.sleep(WRITE_MILLIS)
                args[2]
            }

            "hashCode" -> System.identityHashCode(proxy)

            "equals" -> proxy === args[0]

            "toString" -> "FakeLine"

            else -> throw UnsupportedOperationException("FakeLine does not support ${method.name}")
        }
    } as SourceDataLine

    private companion object {
        const val DEADLINE_SECONDS = 10L
        const val WRITE_MILLIS = 1L
        const val LINE_BUFFER_BYTES = 4_096
    }
}
