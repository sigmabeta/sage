package net.sigmabeta.sage.audio.gain

import kotlin.concurrent.Volatile

/**
 * Keyed gain stages and one smoothed output gain, applied in place to mono float frames.
 *
 * Each stage is a named scale; the product of every registered stage is the target gain, and an
 * empty registry is unity. [process] moves the applied gain toward that target by at most
 * [rampStep] per frame, so a stage change fades instead of clicking, and clamps every output
 * sample to [MIN_SAMPLE]..[MAX_SAMPLE].
 *
 * The registry is copy-on-write and published through a volatile field, so [setStage] and
 * [clearStage] may run on any thread while the audio thread calls [process] without a lock.
 * [targetGain] is safe to read from any thread. The applied gain ([appliedGain]) is owned by the
 * audio thread: exactly one thread may call [process], and the ramp carries over between calls.
 *
 * @param maxGain the largest scale a single stage may hold.
 * @param rampStep the largest change in applied gain per frame, in gain units.
 */
class GainProcessor(
    val maxGain: Double = DEFAULT_MAX_GAIN,
    val rampStep: Double = DEFAULT_RAMP_STEP,
) {
    init {
        require(maxGain > 0.0 && maxGain.isFinite()) {
            "maxGain must be finite and positive, was $maxGain."
        }
        require(rampStep > 0.0 && rampStep.isFinite()) {
            "rampStep must be finite and positive, was $rampStep."
        }
    }

    @Volatile
    private var published = Published(emptyMap(), UNITY)

    // Written only by the audio thread inside process(); the ramp carries over between calls.
    private var applied = STARTING_GAIN

    /** The product of every registered stage scale; unity when the registry is empty. */
    val targetGain: Double
        get() = published.targetGain

    /** The gain applied to the next frame. Audio thread only. */
    val appliedGain: Double
        get() = applied

    /** Registers [key] at [scale], clamped to `0.0..maxGain`. Safe from any thread. */
    fun setStage(key: String, scale: Double) {
        publish(published.stages + (key to scale.coerceIn(0.0, maxGain)))
    }

    /** Removes [key]; other stages keep their scales. Safe from any thread. */
    fun clearStage(key: String) {
        if (key !in published.stages) return
        publish(published.stages - key)
    }

    /**
     * Scales `buffer[offset until offset + count]` in place and advances the ramp by one step per
     * frame.
     *
     * Each frame is multiplied by the gain in force when the frame starts and clamped to
     * [MIN_SAMPLE]..[MAX_SAMPLE], then the applied gain moves toward the target by at most
     * [rampStep]. When the target and the applied gain are both unity and the whole buffer is
     * requested, the buffer is left untouched. Only one thread may call this at a time.
     */
    fun process(
        buffer: FloatArray,
        offset: Int = 0,
        count: Int = buffer.size - offset,
    ) {
        require(offset >= 0 && count >= 0 && offset + count <= buffer.size) {
            "offset $offset and count $count do not fit a buffer of ${buffer.size} frames."
        }
        val target = published.targetGain
        val wholeBuffer = offset == 0 && count == buffer.size
        if (wholeBuffer && applied == UNITY && target == UNITY) return
        for (index in offset until offset + count) {
            buffer[index] = (buffer[index] * applied).coerceIn(MIN_SAMPLE, MAX_SAMPLE).toFloat()
            applied = approach(target)
        }
    }

    private fun approach(target: Double): Double = when {
        applied < target -> (applied + rampStep).coerceAtMost(target)
        applied > target -> (applied - rampStep).coerceAtLeast(target)
        else -> applied
    }

    private fun publish(stages: Map<String, Double>) {
        var target = UNITY
        for (scale in stages.values) target *= scale
        published = Published(stages, target)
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
    }
}
