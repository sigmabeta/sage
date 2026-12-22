package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/**
 * Lets each key through once, and at most [max] keys in all, so a part of the app that keeps failing can't
 * fill the queue. Only an **Event** that was accepted counts; one dropped because consent was off may be
 * sent later.
 */
internal class OncePerSession(private val max: Int) {
    private val sent = MutableStateFlow<Set<String>>(emptySet())

    /** Runs [record], which returns whether the Event was accepted, if [key] may still be sent. */
    fun offer(key: String, record: () -> Boolean) {
        // Claimed before recording, so two threads can't both send it, and given back if refused.
        val before = sent.getAndUpdate { if (allows(it, key)) it + key else it }
        if (allows(before, key) && !record()) sent.update { it - key }
    }

    private fun allows(sent: Set<String>, key: String) = key !in sent && sent.size < max
}
