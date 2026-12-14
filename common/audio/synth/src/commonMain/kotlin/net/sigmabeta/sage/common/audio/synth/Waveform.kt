package net.sigmabeta.sage.common.audio.synth

/** A waveform [Synth] can render. */
sealed interface Waveform {
    /** A pure sine wave. */
    data object Sine : Waveform

    /**
     * A two-level square wave.
     *
     * [dutyCycle] is the fraction of each period spent at the high level,
     * read as [effectiveDutyCycle] so out-of-range values clamp to 0..1.
     */
    data class Square(val dutyCycle: Float = DEFAULT_DUTY_CYCLE) : Waveform {
        /** [dutyCycle] clamped to 0..1, the value the renderer uses. */
        val effectiveDutyCycle: Float get() = dutyCycle.coerceIn(MIN_DUTY_CYCLE, MAX_DUTY_CYCLE)

        companion object {
            /** The duty cycle that spends half of each period high. */
            const val DEFAULT_DUTY_CYCLE = 0.5f

            private const val MIN_DUTY_CYCLE = 0f
            private const val MAX_DUTY_CYCLE = 1f
        }
    }

    /**
     * White noise from a deterministic pseudo-random sequence.
     *
     * The same [seed] and the same rendered frames always produce identical samples; different
     * seeds produce different samples. [filter] optionally shapes the noise into a short, sharp
     * percussive tick: low-pass for a duller body, high-pass for a brighter click.
     */
    data class Noise(
        val seed: Int = DEFAULT_SEED,
        val filter: NoiseFilter = NoiseFilter.None,
    ) : Waveform {
        companion object {
            /** The seed a noise waveform uses unless the caller names one. */
            const val DEFAULT_SEED = 0
        }
    }
}

/** Optional one-pole filter applied to the [Waveform.Noise] samples as they are rendered. */
sealed interface NoiseFilter {
    /** White noise without a filter. */
    data object None : NoiseFilter

    /** A one-pole low-pass at [cutoffHz], for a duller, rounder burst. */
    data class LowPass(val cutoffHz: Double = DEFAULT_LOW_PASS_HZ) : NoiseFilter {
        companion object {
            /** The low-pass cutoff used unless the caller names one. */
            const val DEFAULT_LOW_PASS_HZ = 2_000.0
        }
    }

    /** A one-pole high-pass at [cutoffHz], for a short, bright click. */
    data class HighPass(val cutoffHz: Double = DEFAULT_HIGH_PASS_HZ) : NoiseFilter {
        companion object {
            /** The high-pass cutoff used unless the caller names one. */
            const val DEFAULT_HIGH_PASS_HZ = 6_000.0
        }
    }
}
