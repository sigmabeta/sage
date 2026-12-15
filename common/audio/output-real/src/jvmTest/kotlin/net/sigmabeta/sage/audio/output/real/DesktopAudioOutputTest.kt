package net.sigmabeta.sage.audio.output.real

import net.sigmabeta.sage.audio.output.AudioOutput
import net.sigmabeta.sage.audio.output.AudioOutputError
import net.sigmabeta.sage.audio.output.AudioPerformanceMode
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioSharingMode
import net.sigmabeta.sage.audio.output.AudioStreamOptions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Smoke tests against the machine's real audio line. Each test prints why and passes when no line is
 * available, so a headless CI runner without audio still goes green.
 */
class DesktopAudioOutputTest {
    @Test
    fun `a started desktop output plays a short tone and advances its clock`() {
        val sampleRate = 44_100
        val toneFrames = sampleRate * TONE_MILLIS / 1_000
        var renderedFrames = 0
        val output = DesktopAudioOutput(
            sampleRate = sampleRate,
            renderer = { buffer, frames ->
                for (index in 0 until frames) {
                    val position = renderedFrames + index
                    buffer[index] = if (position < toneFrames) {
                        (TONE_AMPLITUDE * sin(TWO_PI * TONE_HZ * position / sampleRate)).toFloat()
                    } else {
                        0f
                    }
                }
                renderedFrames += frames
                frames
            },
        )

        if (!startOrSkip(output)) return
        try {
            awaitUntil { output.framesPlayed > 0L }
            assertTrue(
                output.framesPlayed > 0,
                "the desktop output played no frames within $DEADLINE_SECONDS seconds",
            )
        } finally {
            output.stop()
        }
    }

    @Test
    fun `a throwing renderer stops feeding without reaching the uncaught-exception handler`() {
        val calls = AtomicInteger()
        val uncaught = AtomicReference<Throwable?>(null)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught.set(e) }
        val output = DesktopAudioOutput(
            sampleRate = SAMPLE_RATE,
            renderer = { _, _ ->
                calls.incrementAndGet()
                error("renderer failure for the test")
            },
        )
        try {
            if (!startOrSkip(output)) return
            awaitUntil { calls.get() > 0 }
            Thread.sleep(SETTLE_MILLIS)

            assertEquals(1, calls.get(), "the render thread stopped feeding after the renderer threw")
            assertNull(uncaught.get(), "the renderer's exception reached the uncaught-exception handler")

            output.stop()
            output.start()
            awaitUntil { calls.get() > 1 }
            assertEquals(2, calls.get(), "stop() and start() recover with a new render thread")
        } finally {
            output.stop()
            Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        }
    }

    @Test
    fun `a restart never overlaps a render thread that a slow stop left running`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val rendering = AtomicInteger()
        val maxRendering = AtomicInteger()
        val output = DesktopAudioOutput(
            sampleRate = SAMPLE_RATE,
            renderer = { buffer, frames ->
                maxRendering.accumulateAndGet(rendering.incrementAndGet(), ::maxOf)
                entered.countDown()
                release.await()
                buffer.fill(0f, 0, frames)
                rendering.decrementAndGet()
                frames
            },
        )
        try {
            if (!startOrSkip(output)) return
            assertTrue(entered.await(DEADLINE_SECONDS, TimeUnit.SECONDS), "the renderer was called")

            output.stop() // the join times out: the render thread is blocked in the renderer
            assertFailsWith<IllegalStateException> { output.start() }

            release.countDown()
            output.start()
            output.stop()
            assertEquals(1, maxRendering.get(), "the renderer ran on one thread at a time")
        } finally {
            release.countDown()
            output.stop()
        }
    }

    @Test
    fun `the defaults keep a mono shared line with a 512-frame burst`() {
        val output = DesktopAudioOutput(sampleRate = SAMPLE_RATE, renderer = { _, frames -> frames })

        val facts = output.streamFacts
        assertEquals(1, facts.channelCount)
        assertEquals(AudioPerformanceMode.None, facts.performanceMode)
        assertEquals(AudioSharingMode.Shared, facts.sharingMode)
        assertEquals(512, facts.framesPerBurst)
        assertNull(facts.latencyMillis, "no latency before the line opens")
    }

    @Test
    fun `pause resume and flush do nothing while stopped`() {
        val calls = AtomicInteger()
        val output = DesktopAudioOutput(sampleRate = SAMPLE_RATE, renderer = { _, frames ->
            calls.incrementAndGet()
            frames
        })

        output.pause()
        output.resume()
        output.flush()

        assertEquals(0L, output.framesPlayed)
        assertEquals(0, calls.get())
    }

    @Test
    fun `a stereo line takes interleaved frames and advances its clock in frames`() {
        val bufferSizes = mutableSetOf<Int>()
        val tone = ToneRenderer(SAMPLE_RATE, channels = 2)
        val output = DesktopAudioOutput(
            sampleRate = SAMPLE_RATE,
            renderer = { buffer, frames ->
                synchronized(bufferSizes) { bufferSizes += buffer.size }
                tone.render(buffer, frames)
            },
            options = AudioStreamOptions(channelCount = AudioStreamOptions.STEREO),
        )
        assertEquals(2, output.streamFacts.channelCount)

        if (!startOrSkip(output)) return
        try {
            awaitUntil { output.framesPlayed > 0L }
            assertTrue(output.framesPlayed > 0L, "the stereo line played no frames")
            assertEquals(setOf(512 * 2), synchronized(bufferSizes) { bufferSizes.toSet() })
            val latency = assertNotNull(output.streamFacts.latencyMillis)
            // Four 512-frame bursts of 4-byte frames: the same duration as the mono default.
            assertTrue(latency in 1..200, "a stereo line buffer of four bursts, not eight: $latency ms")
        } finally {
            output.stop()
        }
    }

    @Test
    fun `a bigger line buffer option gives a longer line`() {
        val small = DesktopAudioOutput(sampleRate = SAMPLE_RATE, renderer = ToneRenderer(SAMPLE_RATE))
        val big = DesktopAudioOutput(
            sampleRate = SAMPLE_RATE,
            renderer = ToneRenderer(SAMPLE_RATE),
            options = AudioStreamOptions(lineBufferFrames = 16_384),
        )

        if (!startOrSkip(small)) return
        val smallLatency = try {
            assertNotNull(small.streamFacts.latencyMillis)
        } finally {
            small.stop()
        }
        if (!startOrSkip(big)) return
        val bigLatency = try {
            assertNotNull(big.streamFacts.latencyMillis)
        } finally {
            big.stop()
        }

        assertTrue(bigLatency > smallLatency, "16 384 frames ($bigLatency ms) outlast 2 048 ($smallLatency ms)")
    }

    @Test
    fun `pause freezes the clock and the renderer, and resume carries on`() {
        val calls = AtomicInteger()
        val tone = ToneRenderer(SAMPLE_RATE)
        val output = DesktopAudioOutput(sampleRate = SAMPLE_RATE, renderer = { buffer, frames ->
            calls.incrementAndGet()
            tone.render(buffer, frames)
        })

        if (!startOrSkip(output)) return
        try {
            awaitUntil { output.framesPlayed > 0L }
            output.pause()
            Thread.sleep(SETTLE_MILLIS)
            val pausedFrames = output.framesPlayed
            val pausedCalls = calls.get()
            Thread.sleep(SETTLE_MILLIS)

            assertEquals(pausedFrames, output.framesPlayed, "the clock is frozen while paused")
            assertEquals(pausedCalls, calls.get(), "the renderer is not called while paused")

            output.pause() // a second pause is harmless
            output.resume()
            awaitUntil { output.framesPlayed > pausedFrames }
            assertTrue(output.framesPlayed > pausedFrames, "the clock advances after resume")
            // The line first plays the audio it kept, so the renderer is called once there is room.
            awaitUntil { calls.get() > pausedCalls }
            assertTrue(calls.get() > pausedCalls, "the renderer is called again after resume")
        } finally {
            output.stop()
        }
    }

    @Test
    fun `flush while playing or paused keeps the clock moving forward`() {
        val output = DesktopAudioOutput(sampleRate = SAMPLE_RATE, renderer = ToneRenderer(SAMPLE_RATE))

        if (!startOrSkip(output)) return
        try {
            awaitUntil { output.framesPlayed > 0L }
            val beforeFlush = output.framesPlayed
            output.flush()
            assertTrue(output.framesPlayed >= beforeFlush, "a flush never moves the clock backwards")
            awaitUntil { output.framesPlayed > beforeFlush }
            assertTrue(output.framesPlayed > beforeFlush, "the output keeps playing after a flush")

            output.pause()
            val paused = output.framesPlayed
            output.flush()
            assertTrue(output.framesPlayed >= paused, "a paused flush never moves the clock backwards")
            output.resume()
            awaitUntil { output.framesPlayed > paused }
            assertTrue(output.framesPlayed > paused, "a flushed pause resumes with fresh audio")
        } finally {
            output.stop()
        }
    }

    @Test
    fun `stop ends a pause and a restart plays`() {
        val output = DesktopAudioOutput(sampleRate = SAMPLE_RATE, renderer = ToneRenderer(SAMPLE_RATE))

        if (!startOrSkip(output)) return
        try {
            awaitUntil { output.framesPlayed > 0L }
            output.pause()
            output.stop()
            val stopped = output.framesPlayed
            output.start()
            awaitUntil { output.framesPlayed > stopped }
            assertTrue(output.framesPlayed > stopped, "the restarted output is playing, not paused")
        } finally {
            output.stop()
        }
    }

    @Test
    fun `a throwing renderer reaches the error listener on the render thread`() {
        val heard = LinkedBlockingQueue<Pair<AudioOutputError, String>>()
        val output = DesktopAudioOutput(sampleRate = SAMPLE_RATE, renderer = { _, _ ->
            error("renderer failure for the test")
        })
        output.setErrorListener { heard += it to Thread.currentThread().name }

        if (!startOrSkip(output)) return
        try {
            val (error, thread) = assertNotNull(heard.poll(DEADLINE_SECONDS, TimeUnit.SECONDS))
            assertEquals(AudioOutputError.Kind.RendererFailed, error.kind)
            assertEquals("renderer failure for the test", error.cause?.message)
            assertEquals(RENDER_THREAD_NAME, thread)
            Thread.sleep(SETTLE_MILLIS)
            assertTrue(heard.isEmpty(), "one error per failed stream")
        } finally {
            output.stop()
        }
    }

    @Test
    fun `a line that closes under the render thread reports a disconnect and the listener can recover`() {
        val heard = LinkedBlockingQueue<AudioOutputError>()
        val output = DesktopAudioOutput(sampleRate = SAMPLE_RATE, renderer = ToneRenderer(SAMPLE_RATE))
        output.setErrorListener { error ->
            // Recover from inside the callback, on the render thread: it must not deadlock.
            output.stop()
            heard += error
        }

        if (!startOrSkip(output)) return
        try {
            awaitUntil { output.framesPlayed > 0L }
            output.closeLineForTest()

            val error = assertNotNull(heard.poll(DEADLINE_SECONDS, TimeUnit.SECONDS), "the listener heard the loss")
            assertEquals(AudioOutputError.Kind.Disconnected, error.kind)

            val stopped = output.framesPlayed
            output.start()
            awaitUntil { output.framesPlayed > stopped }
            assertTrue(output.framesPlayed > stopped, "a restart after the disconnect plays")
        } finally {
            output.setErrorListener(null)
            output.stop()
        }
    }

    @Test
    fun `stopping does not reach the error listener`() {
        val heard = AtomicInteger()
        val output = DesktopAudioOutput(sampleRate = SAMPLE_RATE, renderer = ToneRenderer(SAMPLE_RATE))
        output.setErrorListener { heard.incrementAndGet() }

        if (!startOrSkip(output)) return
        awaitUntil { output.framesPlayed > 0L }
        output.stop()
        Thread.sleep(SETTLE_MILLIS)

        assertEquals(0, heard.get())
    }

    /** Starts [output], or prints why and returns `false` when this machine has no usable line. */
    private fun startOrSkip(output: AudioOutput): Boolean = try {
        output.start()
        true
    } catch (unavailable: IllegalStateException) {
        println("no audio output line (${unavailable.cause ?: unavailable}); skipping the desktop output test")
        false
    }

    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(DEADLINE_SECONDS)
        while (!condition() && System.nanoTime() < deadline) {
            Thread.sleep(POLL_MILLIS)
        }
    }

    private companion object {
        const val SAMPLE_RATE = 44_100
        const val TONE_HZ = 440.0
        const val TONE_AMPLITUDE = 0.2
        const val TONE_MILLIS = 150
        const val DEADLINE_SECONDS = 10L
        const val POLL_MILLIS = 10L
        const val SETTLE_MILLIS = 200L
        const val TWO_PI = 2 * PI
        const val RENDER_THREAD_NAME = "sage-audio-output"
    }
}

/** A quiet interleaved 440 Hz tone, the same sample on every channel. */
private class ToneRenderer(private val sampleRate: Int, private val channels: Int = 1) : AudioRenderer {
    private var position = 0L

    override fun render(buffer: FloatArray, frames: Int): Int {
        for (frame in 0 until frames) {
            val sample = (0.1 * sin(2 * PI * 440.0 * (position + frame) / sampleRate)).toFloat()
            for (channel in 0 until channels) buffer[frame * channels + channel] = sample
        }
        position += frames
        return frames
    }
}
