package net.sigmabeta.sage.audio.output.real

import net.sigmabeta.sage.audio.output.AudioOutput
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
    }
}
