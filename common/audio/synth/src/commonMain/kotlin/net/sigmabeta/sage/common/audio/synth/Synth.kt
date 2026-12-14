package net.sigmabeta.sage.common.audio.synth

import kotlin.math.PI
import kotlin.math.sin

/**
 * Renders one note of a [Waveform] into a mono `FloatArray`.
 *
 * The renderer is stateless: each call starts a fresh oscillator at phase zero, applies the
 * [Envelope]'s shape over exactly `frameCount` frames, and *adds* each sample into [output] so
 * several calls mix into the same buffer. The written samples stay within
 * [MIN_SAMPLE]..[MAX_SAMPLE] whatever the [gain].
 */
object Synth {
    /** Lowest sample value the renderer writes. */
    const val MIN_SAMPLE = -1f

    /** Highest sample value the renderer writes. */
    const val MAX_SAMPLE = 1f

    /**
     * Renders [frameCount] frames of [waveform] at [frequencyHz] and [sampleRate], starting at
     * [offset] in [output], adding each sample to whatever is already there.
     *
     * [frequencyHz] must not be negative; the noise waveform ignores it. [gain] is the linear
     * amplitude, so 1.0 is full scale before the output clamp. The call allocates nothing per
     * frame.
     */
    fun render(
        waveform: Waveform,
        frequencyHz: Double,
        sampleRate: Int,
        envelope: Envelope,
        output: FloatArray,
        offset: Int = 0,
        frameCount: Int = output.size - offset,
        gain: Double = 1.0,
    ) {
        require(sampleRate > 0) { "sampleRate must be positive" }
        require(frequencyHz >= 0.0) { "frequencyHz must not be negative" }
        require(offset >= 0) { "offset must not be negative" }
        require(frameCount >= 0) { "frameCount must not be negative" }
        require(offset + frameCount <= output.size) { "offset + frameCount must fit in output" }
        if (frameCount == 0) return

        val shape = envelope.shape(noteFrames = frameCount, sampleRate = sampleRate)
        val voice = Voice(waveform, sampleRate, frequencyHz)
        for (frame in 0 until frameCount) {
            val sample = voice.next() * shape.amplitudeAt(frame) * gain.toFloat()
            val index = offset + frame
            output[index] = (output[index] + sample).coerceIn(MIN_SAMPLE, MAX_SAMPLE)
        }
    }
}

/** One run of the oscillator; its phase advances once per rendered frame. */
private class Voice(
    private val waveform: Waveform,
    sampleRate: Int,
    frequencyHz: Double,
) {
    private val phaseStep = frequencyHz / sampleRate
    private var phase = 0.0

    fun next(): Float = when (waveform) {
        Waveform.Sine -> nextSine()
        is Waveform.Square -> nextSquare(waveform.effectiveDutyCycle)
    }

    private fun nextSine(): Float {
        val sample = sin(TWO_PI * phase).toFloat()
        advancePhase()
        return sample
    }

    private fun nextSquare(dutyCycle: Float): Float {
        val sample = if (phase < dutyCycle) HIGH_LEVEL else LOW_LEVEL
        advancePhase()
        return sample
    }

    private fun advancePhase() {
        phase = (phase + phaseStep) % PHASE_PERIOD
    }

    private companion object {
        const val TWO_PI = 2.0 * PI
        const val PHASE_PERIOD = 1.0
        const val HIGH_LEVEL = 1f
        const val LOW_LEVEL = -1f
    }
}
