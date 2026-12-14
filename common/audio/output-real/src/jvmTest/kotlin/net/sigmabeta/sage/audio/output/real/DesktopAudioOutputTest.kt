package net.sigmabeta.sage.audio.output.real

import java.util.concurrent.TimeUnit
import javax.sound.sampled.LineUnavailableException
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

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

        try {
            output.start()
        } catch (unavailable: LineUnavailableException) {
            println("no audio output line (${unavailable.message}); skipping the desktop output smoke test")
            return
        } catch (unsupported: IllegalArgumentException) {
            println("no audio format supported at $sampleRate Hz (${unsupported.message}); skipping")
            return
        }

        try {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(START_DEADLINE_SECONDS)
            while (output.framesPlayed == 0L && System.nanoTime() < deadline) {
                Thread.sleep(POLL_MILLIS)
            }
            assertTrue(
                output.framesPlayed > 0,
                "the desktop output played no frames within $START_DEADLINE_SECONDS seconds",
            )
        } finally {
            output.stop()
        }
    }

    private companion object {
        const val TONE_HZ = 440.0
        const val TONE_AMPLITUDE = 0.2
        const val TONE_MILLIS = 150
        const val START_DEADLINE_SECONDS = 10L
        const val POLL_MILLIS = 10L
        const val TWO_PI = 2 * PI
    }
}
