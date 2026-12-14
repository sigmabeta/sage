package net.sigmabeta.sage.common.audio.synth

import kotlin.math.PI
import kotlin.math.exp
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

/** One run of the oscillator; its phase and filter advance once per rendered frame. */
private class Voice(
    private val waveform: Waveform,
    sampleRate: Int,
    frequencyHz: Double,
) {
    private val phaseStep = frequencyHz / sampleRate
    private var phase = 0.0
    private val noise = waveform as? Waveform.Noise
    private var noiseState = noise?.seed ?: 0
    private val filterAlpha = noise?.let { onePoleCoefficient(it.filter, sampleRate) } ?: 0.0
    private var filterLastInput = 0f
    private var filterLastOutput = 0f

    fun next(): Float = when (waveform) {
        Waveform.Sine -> nextSine()
        is Waveform.Square -> nextSquare(waveform.effectiveDutyCycle)
        is Waveform.Noise -> nextNoise(waveform)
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

    private fun nextNoise(noise: Waveform.Noise): Float {
        noiseState = noiseState * LCG_MULTIPLIER + LCG_INCREMENT
        val raw = ((noiseState shr NOISE_SHIFT) / NOISE_SCALE).coerceIn(LOW_LEVEL, HIGH_LEVEL)
        return when (noise.filter) {
            NoiseFilter.None -> raw
            is NoiseFilter.LowPass -> lowPass(raw)
            is NoiseFilter.HighPass -> highPass(raw)
        }
    }

    private fun lowPass(sample: Float): Float {
        filterLastOutput = ((UNITY - filterAlpha) * sample + filterAlpha * filterLastOutput).toFloat()
        filterLastInput = sample
        return filterLastOutput
    }

    private fun highPass(sample: Float): Float {
        filterLastOutput = (filterAlpha * (filterLastOutput + sample - filterLastInput)).toFloat()
        filterLastInput = sample
        return filterLastOutput
    }

    private fun advancePhase() {
        phase = (phase + phaseStep) % PHASE_PERIOD
    }

    private companion object {
        const val TWO_PI = 2.0 * PI
        const val PHASE_PERIOD = 1.0
        const val UNITY = 1.0
        const val HIGH_LEVEL = 1f
        const val LOW_LEVEL = -1f

        // A 32-bit linear congruential generator: branch-free, allocation-free and identical on
        // every target (Kotlin's Int arithmetic wraps).
        const val LCG_MULTIPLIER = 1_664_525
        const val LCG_INCREMENT = 1_013_904_223
        const val NOISE_SHIFT = 8
        const val NOISE_SCALE = 8_388_608f
    }
}

/** The one-pole smoothing coefficient for [filter] at [sampleRate]; 0 when there is no filter. */
private fun onePoleCoefficient(filter: NoiseFilter, sampleRate: Int): Double = when (filter) {
    NoiseFilter.None -> 0.0
    is NoiseFilter.LowPass -> onePoleCoefficient(filter.cutoffHz, sampleRate)
    is NoiseFilter.HighPass -> onePoleCoefficient(filter.cutoffHz, sampleRate)
}

private fun onePoleCoefficient(cutoffHz: Double, sampleRate: Int): Double {
    require(cutoffHz > 0.0) { "cutoffHz must be positive" }
    return exp(-2.0 * PI * cutoffHz / sampleRate)
}
