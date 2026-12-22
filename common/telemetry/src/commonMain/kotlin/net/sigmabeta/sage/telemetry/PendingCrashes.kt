package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.updateAndGet

/**
 * Holds the first [capacity] crashes seen before the app's telemetry exists (a browser app listens for
 * errors before its graph is built), hands them over on [attach], then passes every later one straight
 * through.
 */
class PendingCrashes(private val capacity: Int = DEFAULT_CAPACITY) {
    private sealed interface State {
        data class Holding(val crashes: List<TelemetryCrash>) : State

        data class Forwarding(val telemetry: Telemetry) : State
    }

    private val state = MutableStateFlow<State>(State.Holding(emptyList()))

    fun record(crash: TelemetryCrash) {
        val now = state.updateAndGet { current ->
            when {
                current is State.Holding && current.crashes.size < capacity -> State.Holding(current.crashes + crash)
                else -> current
            }
        }
        if (now is State.Forwarding) now.telemetry.recordCrash(crash)
    }

    /**
     * Records the held crashes through [telemetry], then every later one. Waits for the stored [consent]
     * first: until it has loaded it reads as off, and [telemetry] would drop them.
     */
    suspend fun attach(telemetry: Telemetry, consent: TelemetryConsent) {
        consent.enabled.first()
        val before = state.getAndUpdate { State.Forwarding(telemetry) }
        if (before is State.Holding) before.crashes.forEach(telemetry::recordCrash)
    }

    private companion object {
        const val DEFAULT_CAPACITY = 5
    }
}
