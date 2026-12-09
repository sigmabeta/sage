package net.sigmabeta.sage.server.metrics

import io.micrometer.core.instrument.Timer
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds

/**
 * A duration histogram, from [SageMetrics.timer]. The name the app passes is the Micrometer name;
 * Prometheus exposes it with `_seconds` and the distribution suffixes (`resolve_seconds` →
 * `resolve_seconds_count`, `resolve_seconds_sum`).
 */
class SageTimer internal constructor(private val timer: Timer) {
    /** Records an already-measured [duration]. */
    fun record(duration: Duration) {
        timer.record(duration.inWholeNanoseconds, TimeUnit.NANOSECONDS)
    }

    /**
     * Runs [block] and records how long it took, returning its value. The duration is recorded even
     * when the block throws.
     */
    suspend fun <T> time(block: suspend () -> T): T {
        val started = System.nanoTime()
        try {
            return block()
        } finally {
            record((System.nanoTime() - started).nanoseconds)
        }
    }
}
