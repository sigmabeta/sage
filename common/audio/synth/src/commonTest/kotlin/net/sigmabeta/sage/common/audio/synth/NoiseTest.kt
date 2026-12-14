package net.sigmabeta.sage.common.audio.synth

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NoiseTest {
    private val openEnvelope = Envelope(
        attackSeconds = 0.0,
        decaySeconds = 0.0,
        sustainLevel = 1.0,
        releaseSeconds = 0.0,
    )

    private val tickEnvelope = Envelope(
        attackSeconds = 0.0,
        decaySeconds = 0.03,
        sustainLevel = 0.0,
        releaseSeconds = 0.01,
    )

    private fun render(
        waveform: Waveform,
        frames: Int,
        envelope: Envelope = openEnvelope,
    ): FloatArray {
        val buffer = FloatArray(frames)
        Synth.render(waveform, frequencyHz = 0.0, sampleRate = 44_100, envelope = envelope, output = buffer)
        return buffer
    }

    private fun jitter(samples: FloatArray): Double =
        samples.toList().zipWithNext().sumOf { (previous, current) -> abs(current - previous).toDouble() }

    @Test
    fun `the same seed renders identical samples`() {
        val first = render(Waveform.Noise(seed = 42), frames = 1_024)
        val second = render(Waveform.Noise(seed = 42), frames = 1_024)

        assertTrue(first.contentEquals(second))
        assertTrue(first.any { it != 0f })
    }

    @Test
    fun `different seeds render different samples`() {
        val first = render(Waveform.Noise(seed = 42), frames = 1_024)
        val second = render(Waveform.Noise(seed = 7), frames = 1_024)

        assertFalse(first.contentEquals(second))
    }

    @Test
    fun `the filter stage changes the noise`() {
        val plain = render(Waveform.Noise(seed = 3), frames = 1_024)
        val highPassed = render(
            Waveform.Noise(seed = 3, filter = NoiseFilter.HighPass(cutoffHz = 6_000.0)),
            frames = 1_024,
        )
        val lowPassed = render(
            Waveform.Noise(seed = 3, filter = NoiseFilter.LowPass(cutoffHz = 500.0)),
            frames = 1_024,
        )

        assertFalse(plain.contentEquals(highPassed))
        assertFalse(plain.contentEquals(lowPassed))
    }

    @Test
    fun `the low-pass filter smooths the noise`() {
        val plain = render(Waveform.Noise(seed = 3), frames = 4_410)
        val smoothed = render(
            Waveform.Noise(seed = 3, filter = NoiseFilter.LowPass(cutoffHz = 500.0)),
            frames = 4_410,
        )

        assertTrue(jitter(smoothed) < jitter(plain) / 2)
    }

    @Test
    fun `a filtered tick decays to silence`() {
        val buffer = render(
            Waveform.Noise(seed = 7, filter = NoiseFilter.HighPass(cutoffHz = 6_000.0)),
            frames = 4_410,
            envelope = tickEnvelope,
        )
        val peak = buffer.maxOf { abs(it) }
        val tail = buffer.takeLast(441)

        assertTrue(peak > 0.05f)
        assertTrue(tail.all { abs(it) < peak / 10f })
        assertEquals(0f, buffer.last())
    }
}
