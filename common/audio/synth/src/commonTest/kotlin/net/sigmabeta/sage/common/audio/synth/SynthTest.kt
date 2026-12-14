package net.sigmabeta.sage.common.audio.synth

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SynthTest {
    private val openEnvelope = Envelope(
        attackSeconds = 0.0,
        decaySeconds = 0.0,
        sustainLevel = 1.0,
        releaseSeconds = 0.0,
    )

    private fun render(
        waveform: Waveform,
        frequencyHz: Double,
        sampleRate: Int,
        frames: Int,
        gain: Double = 1.0,
        envelope: Envelope = openEnvelope,
    ): FloatArray {
        val buffer = FloatArray(frames)
        Synth.render(waveform, frequencyHz, sampleRate, envelope, buffer, gain = gain)
        return buffer
    }

    private fun risingZeroCrossings(samples: FloatArray): Int =
        samples.toList().zipWithNext().count { (previous, current) -> previous <= 0f && current > 0f }

    @Test
    fun `sine renders the requested frequency at 44_100 Hz`() {
        val buffer = render(Waveform.Sine, frequencyHz = 441.0, sampleRate = 44_100, frames = 44_100)

        assertEquals(441.0, risingZeroCrossings(buffer).toDouble(), 1.0)
    }

    @Test
    fun `sine renders the requested frequency at 48_000 Hz`() {
        val buffer = render(Waveform.Sine, frequencyHz = 480.0, sampleRate = 48_000, frames = 48_000)

        assertEquals(480.0, risingZeroCrossings(buffer).toDouble(), 1.0)
    }

    @Test
    fun `square renders the requested frequency`() {
        val buffer = render(
            Waveform.Square(dutyCycle = 0.5f),
            frequencyHz = 441.0,
            sampleRate = 44_100,
            frames = 44_100,
        )

        assertEquals(441.0, risingZeroCrossings(buffer).toDouble(), 1.0)
    }

    @Test
    fun `square high fraction matches its duty cycle`() {
        for (dutyCycle in listOf(0.25f, 0.5f, 0.75f)) {
            val buffer = render(
                Waveform.Square(dutyCycle = dutyCycle),
                frequencyHz = 441.0,
                sampleRate = 44_100,
                frames = 44_100,
            )
            val highFraction = buffer.count { it > 0f }.toFloat() / buffer.size

            assertEquals(dutyCycle, highFraction, 0.005f)
        }
    }

    @Test
    fun `square clamps its duty cycle to the zero to one range`() {
        assertEquals(1f, Waveform.Square(dutyCycle = 4f).effectiveDutyCycle)
        assertEquals(0f, Waveform.Square(dutyCycle = -4f).effectiveDutyCycle)

        val silent = render(
            Waveform.Square(dutyCycle = 0f),
            frequencyHz = 441.0,
            sampleRate = 44_100,
            frames = 4_410,
        )
        assertTrue(silent.all { it <= 0f })
    }

    @Test
    fun `rendering adds into the buffer at the requested offset only`() {
        val buffer = FloatArray(4_410) { 0.25f }

        Synth.render(
            Waveform.Sine,
            frequencyHz = 441.0,
            sampleRate = 44_100,
            envelope = openEnvelope,
            output = buffer,
            offset = 110,
            frameCount = 1_100,
            gain = 0.25,
        )

        for (frame in 0 until 110) assertEquals(0.25f, buffer[frame])
        for (frame in 1_210 until buffer.size) assertEquals(0.25f, buffer[frame])
        assertTrue((110 until 1_210).any { buffer[it] != 0.25f })
    }

    @Test
    fun `a second note adds onto the first`() {
        val buffer = FloatArray(4_410) { 0.25f }
        val note: (FloatArray) -> Unit = { target ->
            Synth.render(
                Waveform.Sine,
                frequencyHz = 441.0,
                sampleRate = 44_100,
                envelope = openEnvelope,
                output = target,
                gain = 0.25,
            )
        }

        note(buffer)
        val afterFirstNote = buffer.copyOf()
        note(buffer)

        for (frame in buffer.indices) {
            assertEquals(
                (afterFirstNote[frame] - 0.25f) * 2f,
                buffer[frame] - 0.25f,
                1e-5f,
                "frame $frame should double",
            )
        }
    }

    @Test
    fun `output is clamped to the documented range at high gain`() {
        val buffer = FloatArray(4_410) { 0.9f }

        Synth.render(
            Waveform.Sine,
            frequencyHz = 441.0,
            sampleRate = 44_100,
            envelope = openEnvelope,
            output = buffer,
            gain = 4.0,
        )

        assertTrue(buffer.all { it in Synth.MIN_SAMPLE..Synth.MAX_SAMPLE })
        assertTrue(buffer.any { it == Synth.MAX_SAMPLE })
    }

    @Test
    fun `a silent frequency renders silence`() {
        val buffer = render(Waveform.Sine, frequencyHz = 0.0, sampleRate = 44_100, frames = 441)

        assertTrue(buffer.all { abs(it) < 1e-6f })
    }
}
