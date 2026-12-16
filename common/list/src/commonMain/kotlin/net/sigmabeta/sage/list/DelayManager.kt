package net.sigmabeta.sage.list

/** How long a background load waits when its [DelayManager] asks for a delay and none is set. */
const val DEFAULT_LOAD_DELAY_MILLIS: Long = 5_000L

/** Decides whether background loads wait before they start, and for how long. */
interface DelayManager {
    /** Whether a background load should wait for [delayMillis] before it starts. */
    fun shouldDelay(): Boolean

    /** How long a delayed background load waits. */
    fun delayMillis(): Long = DEFAULT_LOAD_DELAY_MILLIS

    companion object {
        /** A delay manager that never delays a background load. */
        val NONE: DelayManager = object : DelayManager {
            override fun shouldDelay(): Boolean = false

            override fun delayMillis(): Long = 0L
        }
    }
}
