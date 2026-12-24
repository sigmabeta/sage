@file:OptIn(ExperimentalAtomicApi::class)

package net.sigmabeta.sage.audio.gain

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.math.roundToInt

/**
 * A per-frame multiplier composed on top of the smoothed applied gain, for a caller-owned envelope
 * such as an end-of-track fade-out.
 *
 * [gainAt] receives the frame's zero-based offset within the current process call (the first
 * frame of the requested range is 0), not an absolute stream position; add the call's start frame
 * if the envelope depends on track position. The returned multiplier is applied in double precision
 * and the output sample is clamped afterwards.
 */
fun interface FrameEnvelope {
    /** The multiplier applied to the frame at [frameIndex] within the current call. */
    fun gainAt(frameIndex: Int): Double
}

/**
 * Keyed gain stages and one smoothed output gain, applied in place to mono or interleaved frames.
 *
 * Each stage is a named scale; the product of every registered stage is the target gain, and an
 * empty registry is unity. [process] and its interleaved and 16-bit counterparts move the applied
 * gain toward that target by at most [rampUpStep] per frame when rising and [rampDownStep] when
 * falling, so a stage change fades instead of clicking, and clamp every output sample to the
 * sample range ([MIN_SAMPLE]..[MAX_SAMPLE] for float, the signed 16-bit range for PCM).
 *
 * The registry is copy-on-write and swapped atomically, so [setStage] and [clearStage] may run on
 * any threads at once without losing a change, while the audio thread calls a process method
 * without a lock.
 * [targetGain] is safe to read from any thread. The applied gain ([appliedGain]) is owned by the
 * audio thread: exactly one thread may call a process method or [resetGain], and the ramp carries
 * over between calls.
 *
 * @param maxGain the largest scale a single stage may hold.
 * @param rampStep the symmetric default change in applied gain per frame, in gain units. Kept for
 *   source compatibility; [rampUpStep] and [rampDownStep] default to it.
 * @param rampUpStep the largest increase in applied gain per frame, in gain units.
 * @param rampDownStep the largest decrease in applied gain per frame, in gain units.
 */
class GainProcessor(
    val maxGain: Double = DEFAULT_MAX_GAIN,
    val rampStep: Double = DEFAULT_RAMP_STEP,
    val rampUpStep: Double = rampStep,
    val rampDownStep: Double = rampStep,
) {
    init {
        require(maxGain > 0.0 && maxGain.isFinite()) {
            "maxGain must be finite and positive, was $maxGain."
        }
        require(rampStep > 0.0 && rampStep.isFinite()) {
            "rampStep must be finite and positive, was $rampStep."
        }
        require(rampUpStep > 0.0 && rampUpStep.isFinite()) {
            "rampUpStep must be finite and positive, was $rampUpStep."
        }
        require(rampDownStep > 0.0 && rampDownStep.isFinite()) {
            "rampDownStep must be finite and positive, was $rampDownStep."
        }
    }

    private val published = AtomicReference(Published(emptyMap(), UNITY))

    // Written only by the audio thread inside a process method or resetGain(); the ramp carries
    // over between calls.
    private var applied = STARTING_GAIN

    /** The product of every registered stage scale; unity when the registry is empty. */
    val targetGain: Double
        get() = published.load().targetGain

    /** The gain applied to the next frame. Audio thread only. */
    val appliedGain: Double
        get() = applied

    /** Registers [key] at [scale], clamped to `0.0..maxGain`. Safe from any thread. */
    fun setStage(key: String, scale: Double) {
        val stage = key to scale.coerceIn(0.0, maxGain)
        updateStages { it + stage }
    }

    /** Removes [key]; other stages keep their scales. Safe from any thread. */
    fun clearStage(key: String) {
        updateStages { it - key }
    }

    /**
     * Sets the applied gain to [gain] immediately, with no ramp, so a new track can fade in from a
     * chosen level (for example `resetGain(0.5)`) or from silence. Defaults to [STARTING_GAIN].
     * Audio thread only.
     */
    fun resetGain(gain: Double = STARTING_GAIN) {
        require(gain >= 0.0 && gain.isFinite()) {
            "gain must be finite and non-negative, was $gain."
        }
        applied = gain
    }

    /**
     * Scales mono float frames `buffer[offset until offset + count]` in place and advances the
     * ramp by one step per frame.
     *
     * Each frame is multiplied by the gain in force when the frame starts (times [envelope]'s
     * multiplier for that frame, when supplied) and clamped to [MIN_SAMPLE]..[MAX_SAMPLE], then the
     * applied gain moves toward the target by at most [rampUpStep] when rising or [rampDownStep]
     * when falling. When the target and the applied gain are both unity, [envelope] is null, and
     * the whole buffer is requested, the buffer is left untouched. Only one thread may call this at
     * a time.
     */
    fun process(
        buffer: FloatArray,
        offset: Int = 0,
        count: Int = buffer.size - offset,
        envelope: FrameEnvelope? = null,
    ) {
        require(offset >= 0 && count >= 0 && offset + count <= buffer.size) {
            "offset $offset and count $count do not fit a buffer of ${buffer.size} frames."
        }
        val target = published.load().targetGain
        val wholeBuffer = offset == 0 && count == buffer.size
        if (canSkip(wholeBuffer, target, envelope)) return
        processFloatFrames(buffer, channels = 1, firstSample = offset, frames = count, target, envelope)
    }

    /**
     * Scales interleaved float frames in place, applying one gain per frame so all channels of a
     * frame share it and the ramp advances once per frame rather than once per sample.
     *
     * `buffer` holds whole frames of [channels] samples each. `offsetFrames` and [frameCount]
     * select the frame range to process (defaulting to the whole buffer), and [envelope] receives
     * each frame's zero-based index within that range. Every sample is clamped to
     * [MIN_SAMPLE]..[MAX_SAMPLE]. Only one thread may call this at a time.
     */
    fun processInterleaved(
        buffer: FloatArray,
        channels: Int,
        offsetFrames: Int = 0,
        frameCount: Int = defaultFrameCount(buffer.size, channels, offsetFrames),
        envelope: FrameEnvelope? = null,
    ) {
        val totalFrames = validateLayout(buffer.size, channels, offsetFrames, frameCount)
        val target = published.load().targetGain
        val wholeBuffer = offsetFrames == 0 && frameCount == totalFrames
        if (canSkip(wholeBuffer, target, envelope)) return
        processFloatFrames(
            buffer,
            channels = channels,
            firstSample = offsetFrames * channels,
            frames = frameCount,
            target = target,
            envelope = envelope,
        )
    }

    /**
     * Scales interleaved signed 16-bit PCM frames in place, applying one gain per frame so all
     * channels of a frame share it and the ramp advances once per frame. [channels] defaults to 1
     * for mono buffers.
     *
     * `buffer` holds whole frames of [channels] samples each. `offsetFrames` and [frameCount]
     * select the frame range to process (defaulting to the whole buffer), and [envelope] receives
     * each frame's zero-based index within that range. Each sample is multiplied in double
     * precision, rounded to the nearest integer and clamped to the signed 16-bit range. When the
     * target and applied gain are unity, [envelope] is null and the whole buffer is requested, the
     * buffer is left untouched. Only one thread may call this at a time.
     */
    fun processPcm16(
        buffer: ShortArray,
        channels: Int = 1,
        offsetFrames: Int = 0,
        frameCount: Int = defaultFrameCount(buffer.size, channels, offsetFrames),
        envelope: FrameEnvelope? = null,
    ) {
        val totalFrames = validateLayout(buffer.size, channels, offsetFrames, frameCount)
        val target = published.load().targetGain
        val wholeBuffer = offsetFrames == 0 && frameCount == totalFrames
        if (canSkip(wholeBuffer, target, envelope)) return
        var sampleIndex = offsetFrames * channels
        for (frame in 0 until frameCount) {
            val frameGain = if (envelope == null) applied else applied * envelope.gainAt(frame)
            repeat(channels) {
                buffer[sampleIndex] = scalePcm16(buffer[sampleIndex], frameGain)
                sampleIndex++
            }
            applied = approach(target)
        }
    }

    private fun canSkip(wholeBuffer: Boolean, target: Double, envelope: FrameEnvelope?): Boolean {
        if (!wholeBuffer || envelope != null) return false
        return applied == UNITY && target == UNITY
    }

    private fun processFloatFrames(
        buffer: FloatArray,
        channels: Int,
        firstSample: Int,
        frames: Int,
        target: Double,
        envelope: FrameEnvelope?,
    ) {
        var sampleIndex = firstSample
        for (frame in 0 until frames) {
            val frameGain = if (envelope == null) applied else applied * envelope.gainAt(frame)
            repeat(channels) {
                val sample = buffer[sampleIndex] * frameGain
                buffer[sampleIndex] = sample.coerceIn(MIN_SAMPLE, MAX_SAMPLE).toFloat()
                sampleIndex++
            }
            applied = approach(target)
        }
    }

    private fun approach(target: Double): Double = when {
        applied < target -> (applied + rampUpStep).coerceAtMost(target)
        applied > target -> (applied - rampDownStep).coerceAtLeast(target)
        else -> applied
    }

    private fun validateLayout(
        sampleCount: Int,
        channels: Int,
        offsetFrames: Int,
        frameCount: Int,
    ): Int {
        require(channels > 0) { "channels must be positive, was $channels." }
        require(sampleCount % channels == 0) {
            "buffer of $sampleCount samples does not split into $channels channels."
        }
        val frames = sampleCount / channels
        require(offsetFrames >= 0 && frameCount >= 0 && offsetFrames + frameCount <= frames) {
            "offsetFrames $offsetFrames and frameCount $frameCount do not fit $frames frames " +
                "of $channels channels."
        }
        return frames
    }

    private fun scalePcm16(sample: Short, gain: Double): Short =
        (sample * gain)
            .roundToInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            .toShort()

    /** Applies [change] to the latest stages, again if another thread published some meanwhile. */
    private inline fun updateStages(change: (Map<String, Double>) -> Map<String, Double>) {
        while (true) {
            val current = published.load()
            val stages = change(current.stages)
            if (published.compareAndSet(current, Published(stages, productOf(stages)))) return
        }
    }

    private fun productOf(stages: Map<String, Double>): Double {
        var product = UNITY
        for (scale in stages.values) product *= scale
        return product
    }

    private class Published(val stages: Map<String, Double>, val targetGain: Double)

    companion object {
        /** The applied gain a fresh processor starts at, so it passes audio unchanged. */
        const val STARTING_GAIN = 1.0

        /** The default bound on a single stage's scale. */
        const val DEFAULT_MAX_GAIN = 5.0

        private const val RAMP_SECONDS = 0.010
        private const val RAMP_SAMPLE_RATE = 48_000.0

        /**
         * The default ramp step: full scale in 10 ms at 48 kHz, i.e.
         * `1.0 / (0.010 s * 48_000 frames/s)` — about 0.00208 gain per frame. A caller at another
         * sample rate passes `1.0 / (rampMillis / 1000.0 * sampleRate)` as [rampStep].
         */
        const val DEFAULT_RAMP_STEP = 1.0 / (RAMP_SECONDS * RAMP_SAMPLE_RATE)

        /** The floor every output sample is clamped to. */
        const val MIN_SAMPLE = -1.0

        /** The ceiling every output sample is clamped to. */
        const val MAX_SAMPLE = 1.0

        private const val UNITY = 1.0

        private fun defaultFrameCount(sampleCount: Int, channels: Int, offsetFrames: Int): Int {
            require(channels > 0) { "channels must be positive, was $channels." }
            return sampleCount / channels - offsetFrames
        }
    }
}
