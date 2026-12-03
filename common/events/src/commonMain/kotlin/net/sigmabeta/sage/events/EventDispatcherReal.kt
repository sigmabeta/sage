@file:OptIn(ExperimentalAtomicApi::class)

package net.sigmabeta.sage.events

import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.appcomm.EventDispatcher
import net.sigmabeta.sage.appcomm.EventSink
import net.sigmabeta.sage.appcomm.SageEvent
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Logs each [SageEvent] to [Analytics] and fans it out to the registered [EventSink]s.
 *
 * [sendEvent], [addEventSink] and [removeEventSink] are safe to call from any thread. The sinks
 * are an immutable set swapped atomically on every change, and a send delivers to the snapshot it
 * read when it started, outside any lock. A sink may therefore add or remove sinks, itself
 * included, from inside its own `sendEvent` without deadlock or a skipped sink.
 *
 * Sinks run on the sending thread, in registration order. Adding a sink that is already
 * registered does nothing.
 *
 * Registration takes effect for sends that start after the call returns:
 * - A sink added during a delivery does not receive the in-flight event.
 * - A sink removed during a delivery may still receive the event in flight (and any other
 *   delivery already under way on another thread), but no event whose send starts after
 *   [removeEventSink] returns.
 */
class EventDispatcherReal(
    private val analytics: Analytics,
) : EventDispatcher {
    private val eventSinks = AtomicReference<Set<EventSink>>(emptySet())

    override val sendEvent: (SageEvent) -> Unit = { event ->
        analytics.logEvent(event)
        sendToSinks(event)
    }

    override fun addEventSink(sink: EventSink) {
        update { it + sink }
    }

    override fun removeEventSink(sink: EventSink) {
        update { it - sink }
    }

    private inline fun update(change: (Set<EventSink>) -> Set<EventSink>) {
        while (true) {
            val current = eventSinks.load()
            if (eventSinks.compareAndSet(current, change(current))) return
        }
    }

    private fun sendToSinks(event: SageEvent) {
        eventSinks.load().forEach {
            it.sendEvent(event)
        }
    }
}
