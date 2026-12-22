package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import net.sigmabeta.sage.analytics.http.capLength

/**
 * The rule every source of `error` **Events** follows: one Event per operation, and at most
 * [maxPerSession] in all, so a part of the app that keeps failing can't fill the queue. Only an Event
 * that [Telemetry] accepted counts; one dropped because consent was off may be sent later.
 *
 * Each source has its own instance, and so its own count.
 */
internal class ErrorEvents(private val maxPerSession: Int = TelemetryErrorForwarder.DEFAULT_MAX_EVENTS_PER_SESSION) {
    private val sent = MutableStateFlow<Set<String>>(emptySet())

    /** Records an error of [operation] in [telemetry] if the rule allows. A blank operation is `unknown`. */
    fun record(telemetry: Telemetry, operation: String?) {
        val name = operation?.takeIf(String::isNotBlank)
            ?.let { capLength(it, MAX_OPERATION_LENGTH) }
            ?: TelemetryErrorForwarder.UNKNOWN_OPERATION
        // Claimed before recording, so two threads can't both send it, and given back if refused.
        val before = sent.getAndUpdate { if (allows(it, name)) it + name else it }
        if (allows(before, name) && !telemetry.recordError(name)) sent.update { it - name }
    }

    private fun allows(sent: Set<String>, name: String) = name !in sent && sent.size < maxPerSession

    companion object {
        const val MAX_OPERATION_LENGTH = 64
    }
}
