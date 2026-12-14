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
}
