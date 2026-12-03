package net.sigmabeta.sage.events

import net.sigmabeta.sage.appcomm.EventSink
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EventDispatcherRealConcurrencyTest {
    @Test
    fun `concurrent sends while sinks register and unregister deliver every event`() {
        val dispatcher = EventDispatcherReal(SilentAnalytics)
        val stableCounts = List(STABLE_SINKS) { AtomicInteger() }
        stableCounts.forEach { count -> dispatcher.addEventSink { count.incrementAndGet() } }

        val failures = Collections.synchronizedList(mutableListOf<Throwable>())
        val missed = AtomicInteger()
        val start = CountDownLatch(1)

        val senders = List(SENDERS) { s ->
            thread(name = "sender-$s") {
                start.await()
                runCatching { repeat(SENDS_PER_THREAD) { n -> dispatcher.sendEvent(NumberedEvent(n)) } }
                    .onFailure { failures += it }
            }
        }
        val churners = List(CHURNERS) { c ->
            thread(name = "churner-$c") {
                start.await()
                runCatching {
                    repeat(CHURNS_PER_THREAD) { n ->
                        val marker = -(c * CHURNS_PER_THREAD + n) - 1
                        val seen = AtomicInteger()
                        val sink = EventSink { event ->
                            if ((event as NumberedEvent).number == marker) seen.incrementAndGet()
                        }
                        dispatcher.addEventSink(sink)
                        // Sent while the sink is registered, so it must arrive exactly once.
                        dispatcher.sendEvent(NumberedEvent(marker))
                        dispatcher.removeEventSink(sink)
                        if (seen.get() != 1) missed.incrementAndGet()
                    }
                }.onFailure { failures += it }
            }
        }
        start.countDown()
        (senders + churners).forEach { it.join() }

        assertTrue(failures.isEmpty(), "delivery threw: ${failures.firstOrNull()}")
        assertEquals(0, missed.get(), "churning sinks missed events sent while registered")
        val expected = SENDERS * SENDS_PER_THREAD + CHURNERS * CHURNS_PER_THREAD
        stableCounts.forEach { assertEquals(expected, it.get()) }
    }

    private companion object {
        const val STABLE_SINKS = 4
        const val SENDERS = 4
        const val SENDS_PER_THREAD = 5_000
        const val CHURNERS = 4
        const val CHURNS_PER_THREAD = 2_000
    }
}
