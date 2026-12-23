package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.updateAndGet

/**
 * A browser app's crashes on their way to [Telemetry]. Holds the first [capacity] different ones seen
 * before the app's telemetry exists (the page listens for errors before its graph is built), hands them
 * over on [attach], then passes later ones straight through.
 *
 * A page lives on after an uncaught error, so one that fails on every frame would fill the queue: a crash
 * with the same exception class and top frame as an earlier one is not sent again, and at most
 * [MAX_PER_SESSION] are sent in a Session. A crash without a stack has only its class to go by, so of those
 * one per class is sent, even if the errors differ. One refused because consent is off doesn't count.
 */
class PendingCrashes(private val capacity: Int = DEFAULT_CAPACITY) {
    private sealed interface State {
        data class Holding(val crashes: List<TelemetryCrash>) : State

        data class Forwarding(val telemetry: Telemetry) : State
    }

    private val state = MutableStateFlow<State>(State.Holding(emptyList()))
    private val limit = OncePerSession(MAX_PER_SESSION)

    fun record(crash: TelemetryCrash) {
        val now = state.updateAndGet { current ->
            if (current is State.Holding && current.hasRoomFor(crash)) {
                State.Holding(current.crashes + crash)
            } else {
                current
            }
        }
        if (now is State.Forwarding) send(crash, now.telemetry)
    }

    /**
     * Records the held crashes through [telemetry], then every later one. Waits for the stored [consent]
     * first: until it has loaded it reads as off, and [telemetry] would drop them.
     */
    suspend fun attach(telemetry: Telemetry, consent: TelemetryConsent) {
        consent.enabled.first()
        val before = state.getAndUpdate { State.Forwarding(telemetry) }
        if (before is State.Holding) before.crashes.forEach { send(it, telemetry) }
    }

    private fun State.Holding.hasRoomFor(crash: TelemetryCrash) =
        crashes.size < capacity && crashes.none { it.identity() == crash.identity() }

    private fun send(crash: TelemetryCrash, telemetry: Telemetry) =
        limit.offer(crash.identity()) { telemetry.recordCrash(crash) }

    private fun TelemetryCrash.identity(): String {
        val topFrame = stack.lineSequence().firstOrNull { it != exceptionClass }
        return "$exceptionClass\n${topFrame.orEmpty()}"
    }

    companion object {
        /** The most crashes one Session sends. */
        const val MAX_PER_SESSION = 20

        private const val DEFAULT_CAPACITY = 5
    }
}
