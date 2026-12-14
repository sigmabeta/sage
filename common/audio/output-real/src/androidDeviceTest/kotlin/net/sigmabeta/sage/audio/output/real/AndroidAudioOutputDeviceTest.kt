package net.sigmabeta.sage.audio.output.real

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.sigmabeta.sage.audio.output.AudioRenderer
import net.sigmabeta.sage.audio.output.AudioStreamFacts
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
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
        const val CLOCK_DEADLINE_MILLIS = 3_000L
        const val POLL_MILLIS = 10L
        const val STATUS_IN_PROGRESS = 2
        const val LOG_TAG = "SageAudioOutput"
        const val RENDER_THREAD_NAME = "sage-audio-output"
    }
}
