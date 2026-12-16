package net.sigmabeta.sage.host

import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals

class ShutdownSignalsTest {
    private val err = ByteArrayOutputStream()
    private val exits = mutableListOf<Int>()
    private val halts = mutableListOf<Int>()
    private var shutdowns = 0

    private fun signals(naming: SignalNaming, again: String = "exiting without waiting") = ShutdownSignals(
        stderr = PrintStream(err, true, Charsets.UTF_8),
        prefix = "my-app",
        stopping = "stopping the service",
        again = again,
        naming = naming,
        shutdown = {
            shutdowns++
            3
        },
        exit = { exits += it },
        halt = { halts += it },
    )

    @Test
    fun `the first signal runs shutdown and exits with its code`() {
        signals(SignalNaming.Sig).handle("TERM")

        assertEquals("my-app: SIGTERM: stopping the service\n", err.toString(Charsets.UTF_8))
        assertEquals(1, shutdowns)
        assertEquals(listOf(3), exits)
        assertEquals(emptyList(), halts)
    }

    @Test
    fun `a second signal halts with 130 without running shutdown again`() {
        val signals = signals(SignalNaming.Sig)
        signals.handle("INT")
        signals.handle("INT")

        assertEquals(
            "my-app: SIGINT: stopping the service\nmy-app: SIGINT again: exiting without waiting\n",
            err.toString(Charsets.UTF_8),
        )
        assertEquals(1, shutdowns)
        assertEquals(listOf(EXIT_INTERRUPTED), halts)
        assertEquals(130, EXIT_INTERRUPTED)
    }

    @Test
    fun `described naming and a custom second message`() {
        val signals = signals(SignalNaming.Described, again = "exiting without waiting for the job")
        signals.handle("INT")
        signals.handle("TERM")

        assertEquals(
            "my-app: interrupt: stopping the service\nmy-app: terminated again: exiting without waiting for the job\n",
            err.toString(Charsets.UTF_8),
        )
    }

    @Test
    fun `naming covers every handled signal and passes others through`() {
        assertEquals("SIGINT", SignalNaming.Sig.spell("INT"))
        assertEquals("SIGTERM", SignalNaming.Sig.spell("TERM"))
        assertEquals("interrupt", SignalNaming.Described.spell("INT"))
        assertEquals("terminated", SignalNaming.Described.spell("TERM"))
        assertEquals("HUP", SignalNaming.Described.spell("HUP"))
    }
}
