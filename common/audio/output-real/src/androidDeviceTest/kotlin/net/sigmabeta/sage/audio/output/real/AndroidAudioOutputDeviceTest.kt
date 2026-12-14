package net.sigmabeta.sage.audio.output.real

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioStreamFacts
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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
 * Opens a real Oboe stream on the device, plays a quiet 440 Hz sine and reports the stream facts
 * the platform granted, through logcat and the instrumentation status (so `am instrument -r` and
 * the Gradle run carry the numbers).
 */
@RunWith(AndroidJUnit4::class)
class AndroidAudioOutputDeviceTest {
    @Test
    fun playsASineThenFreezesAndResumesTheClock() {
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ)
        val output = AndroidAudioOutput(SAMPLE_RATE, sine)
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            SystemClock.sleep(PLAY_MILLIS)
            report(output.streamFacts)

            val beforeStop = output.framesPlayed
            assertTrue(beforeStop > 0L, "framesPlayed advanced while playing: $beforeStop")

            output.stop()
            val frozen = output.framesPlayed
            assertTrue(frozen >= beforeStop, "framesPlayed never moves backwards: $beforeStop then $frozen")
            SystemClock.sleep(FROZEN_CHECK_MILLIS)
            assertEquals(frozen, output.framesPlayed, "framesPlayed is frozen while stopped")

            output.start()
            awaitFramesPlayed(output) { it > frozen }
            output.stop()

            assertTrue(sine.renderedFrames > 0L, "the renderer was called")
            assertEquals(
                setOf(RENDER_THREAD_NAME),
                output.nativeCallerThreads,
                "every native call came from the render thread",
            )
        } finally {
            output.stop()
        }
    }

    @Test
    fun aThrowingRendererStopsFeedingWithoutCrashing() {
        val armed = AtomicBoolean(false)
        val failures = AtomicInteger()
        val uncaught = AtomicReference<Throwable?>(null)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught.set(e) }
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ)
        val output = AndroidAudioOutput(SAMPLE_RATE) { buffer, frames ->
            if (armed.get()) {
                failures.incrementAndGet()
                error("renderer failure for the test")
            }
            sine.render(buffer, frames)
        }
        try {
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            armed.set(true)
            awaitCondition { failures.get() > 0 }
            SystemClock.sleep(SETTLE_MILLIS)
            val stalled = output.framesPlayed
            SystemClock.sleep(FROZEN_CHECK_MILLIS)

            assertEquals(1, failures.get(), "the render thread stopped feeding after the renderer threw")
            assertEquals(stalled, output.framesPlayed, "the clock stops once the stream winds down")
            assertNull(uncaught.get(), "the renderer's exception reached the uncaught-exception handler")

            armed.set(false)
            output.stop()
            output.start()
            awaitFramesPlayed(output) { it > stalled }
        } finally {
            output.stop()
            Thread.setDefaultUncaughtExceptionHandler(previousHandler)
        }
    }

    @Test
    fun aRestartNeverOverlapsARenderThreadAnAbandonedStartLeftRunning() {
        val release = CountDownLatch(1)
        val rendering = AtomicInteger()
        val maxRendering = AtomicInteger()
        val sine = SineRenderer(SAMPLE_RATE, TONE_HZ)
        val output = AndroidAudioOutput(SAMPLE_RATE) { buffer, frames ->
            maxRendering.accumulateAndGet(rendering.incrementAndGet(), ::maxOf)
            release.await()
            val written = sine.render(buffer, frames)
            rendering.decrementAndGet()
            written
        }
        try {
            // The renderer blocks while priming, so the open times out and start() abandons it.
            assertFailsWith<IllegalStateException> { output.start() }
            // The abandoned render thread is still in the renderer: no second one may start.
            assertFailsWith<IllegalStateException> { output.start() }

            release.countDown()
            output.start()
            awaitFramesPlayed(output) { it > 0L }
            output.stop()
            assertEquals(1, maxRendering.get(), "the renderer ran on one thread at a time")
        } finally {
            release.countDown()
            output.stop()
        }
    }

    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + CLOCK_DEADLINE_MILLIS
        while (!condition() && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(POLL_MILLIS)
        }
    }

    /** Polls [output]'s clock until [condition] holds or the deadline passes, then asserts it. */
    private fun awaitFramesPlayed(output: AndroidAudioOutput, condition: (Long) -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + CLOCK_DEADLINE_MILLIS
        while (!condition(output.framesPlayed) && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(POLL_MILLIS)
        }
        val frames = output.framesPlayed
        assertTrue(condition(frames), "framesPlayed reached $frames within $CLOCK_DEADLINE_MILLIS ms")
    }

    private fun report(facts: AudioStreamFacts) {
        val latency = facts.latencyMillis?.toString() ?: "none"
        Log.i(
            LOG_TAG,
            "performanceMode=${facts.performanceMode} sharingMode=${facts.sharingMode} " +
                "framesPerBurst=${facts.framesPerBurst} latencyMs=$latency",
        )
        val status = Bundle().apply {
            putString("sage_audio_performance_mode", facts.performanceMode.name)
            putString("sage_audio_sharing_mode", facts.sharingMode.name)
            putInt("sage_audio_frames_per_burst", facts.framesPerBurst)
            putString("sage_audio_latency_ms", latency)
        }
        // Code 2 is an in-progress status: the runner prints it and does not read it as a result.
        InstrumentationRegistry.getInstrumentation().sendStatus(STATUS_IN_PROGRESS, status)
    }

    /** A quiet sine; counts the frames it rendered. Called only on the output's render thread. */
    private class SineRenderer(sampleRate: Int, hz: Double) : AudioRenderer {
        private val step = 2 * PI * hz / sampleRate
        private var phase = 0.0

        @Volatile
        var renderedFrames = 0L
            private set

        override fun render(buffer: FloatArray, frames: Int): Int {
            for (index in 0 until frames) {
                buffer[index] = (AMPLITUDE * sin(phase)).toFloat()
                phase += step
                if (phase >= 2 * PI) phase -= 2 * PI
            }
            renderedFrames += frames
            return frames
        }
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val TONE_HZ = 440.0
        const val AMPLITUDE = 0.2
        const val PLAY_MILLIS = 300L
        const val FROZEN_CHECK_MILLIS = 100L
        const val SETTLE_MILLIS = 200L
        const val CLOCK_DEADLINE_MILLIS = 3_000L
        const val POLL_MILLIS = 10L
        const val STATUS_IN_PROGRESS = 2
        const val LOG_TAG = "SageAudioOutput"
        const val RENDER_THREAD_NAME = "sage-audio-output"
    }
}
