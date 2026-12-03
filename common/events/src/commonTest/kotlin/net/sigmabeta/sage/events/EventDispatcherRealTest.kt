package net.sigmabeta.sage.events

import net.sigmabeta.sage.appcomm.EventSink
import net.sigmabeta.sage.appcomm.SageEvent
import kotlin.test.Test
import kotlin.test.assertEquals

class EventDispatcherRealTest {
    private val dispatcher = EventDispatcherReal(SilentAnalytics)

    private class Recorder : EventSink {
        val received = mutableListOf<Int>()

        override fun sendEvent(event: SageEvent) {
            received += (event as NumberedEvent).number
        }
    }

    @Test
    fun `every registered sink receives each event once`() {
        val first = Recorder()
        val second = Recorder()
        dispatcher.addEventSink(first)
        dispatcher.addEventSink(second)

        dispatcher.sendEvent(NumberedEvent(1))
        dispatcher.removeEventSink(first)
        dispatcher.sendEvent(NumberedEvent(2))

        assertEquals(listOf(1), first.received)
        assertEquals(listOf(1, 2), second.received)
    }

    @Test
    fun `a sink may remove another sink during delivery`() {
        val removed = Recorder()
        val remover = EventSink { dispatcher.removeEventSink(removed) }
        dispatcher.addEventSink(remover)
        dispatcher.addEventSink(removed)

        dispatcher.sendEvent(NumberedEvent(1))
        dispatcher.sendEvent(NumberedEvent(2))

        // The in-flight event may or may not reach the removed sink; nothing after it does.
        assertEquals(false, 2 in removed.received)
    }

    @Test
    fun `a sink may remove itself during delivery`() {
        val received = mutableListOf<Int>()
        val later = Recorder()
        lateinit var once: EventSink
        once = EventSink { event ->
            received += (event as NumberedEvent).number
            dispatcher.removeEventSink(once)
        }
        dispatcher.addEventSink(once)
        dispatcher.addEventSink(later)

        dispatcher.sendEvent(NumberedEvent(1))
        dispatcher.sendEvent(NumberedEvent(2))

        assertEquals(listOf(1), received)
        assertEquals(listOf(1, 2), later.received)
    }

    @Test
    fun `a sink added during delivery receives only later events`() {
        val added = Recorder()
        val adder = EventSink { dispatcher.addEventSink(added) }
        dispatcher.addEventSink(adder)
        dispatcher.addEventSink(Recorder())

        dispatcher.sendEvent(NumberedEvent(1))
        dispatcher.sendEvent(NumberedEvent(2))

        assertEquals(listOf(2), added.received)
    }

    @Test
    fun `adding a sink twice delivers to it once`() {
        val sink = Recorder()
        dispatcher.addEventSink(sink)
        dispatcher.addEventSink(sink)

        dispatcher.sendEvent(NumberedEvent(1))

        assertEquals(listOf(1), sink.received)
    }
}
