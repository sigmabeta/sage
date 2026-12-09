package net.sigmabeta.sage.server.metrics

import io.micrometer.core.instrument.Counter

/**
 * A monotonically increasing count, from [SageMetrics.counter]. The name the app passes is the
 * Micrometer name; Prometheus exposes a counter with `_total` appended (`resolve_requests` →
 * `resolve_requests_total`).
 */
class SageCounter internal constructor(private val counter: Counter) {
    /** Adds [amount], which must be positive. */
    fun increment(amount: Double = 1.0) {
        counter.increment(amount)
    }
}
