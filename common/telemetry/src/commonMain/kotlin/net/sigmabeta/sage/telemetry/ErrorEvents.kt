package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.analytics.http.capLength

/**
 * The rule every source of `error` **Events** follows: one Event per operation, and at most
 * [maxPerSession] in all ([OncePerSession]).
 *
 * Each source has its own instance, and so its own count.
 */
internal class ErrorEvents(maxPerSession: Int = TelemetryErrorForwarder.DEFAULT_MAX_EVENTS_PER_SESSION) {
    private val limit = OncePerSession(maxPerSession)

    /** Records an error of [operation] in [telemetry] if the rule allows. A blank operation is `unknown`. */
    fun record(telemetry: Telemetry, operation: String?) {
        val name = operation?.takeIf(String::isNotBlank)
            ?.let { capLength(it, MAX_OPERATION_LENGTH) }
            ?: TelemetryErrorForwarder.UNKNOWN_OPERATION
        limit.offer(name) { telemetry.recordError(name) }
    }

    companion object {
        const val MAX_OPERATION_LENGTH = 64
    }
}
