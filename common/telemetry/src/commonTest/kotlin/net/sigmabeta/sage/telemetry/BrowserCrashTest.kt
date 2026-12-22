@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.logging.HatchetError
import net.sigmabeta.sage.testing.FakeTelemetry
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BrowserCrashTest {
    @Test
    fun `an uncaught error becomes a crash with its name, its frames and the recent error tags`() {
        val crash = browserCrash(
            name = "TypeError",
            message = "Cannot read properties of undefined",
            stack = "TypeError: Cannot read properties of undefined\n" +
                "    at open (https://app.example.org/app.js:12:345)",
            rejection = false,
            recentErrors = listOf(HatchetError(1L, "Importer", "js", "Failed to load /home/alice/a.txt")),
        )

        assertEquals(
            TelemetryCrash(
                exceptionClass = "TypeError",
                thread = "main",
                stack = "TypeError\n    at open (https://…/app.js:12:345)",
                recentErrors = listOf("Importer"),
            ),
            crash,
        )
    }

    @Test
    fun `a rejection without an error name is an UnhandledRejection`() {
        val crash = browserCrash(name = null, message = null, stack = null, rejection = true, emptyList())

        assertEquals(TelemetryCrash("UnhandledRejection", "main", "", emptyList()), crash)
    }

    @Test
    fun `an error event without an error object is an Error`() {
        val crash = browserCrash(name = "", message = null, stack = null, rejection = false, emptyList())

        assertEquals("Error", crash.exceptionClass)
    }

    @Test
    fun `crashes before telemetry exists are replayed in order, at most five`() = runTest {
        val pending = PendingCrashes()
        val telemetry = FakeTelemetry()

        repeat(7) { pending.record(crash("Early$it")) }
        pending.attach(telemetry, FakeTelemetryConsent())
        pending.record(crash("Late"))

        assertEquals(
            listOf("Early0", "Early1", "Early2", "Early3", "Early4", "Late"),
            telemetry.crashes.map { it.exceptionClass },
        )
    }

    @Test
    fun `crashes are held until the stored consent has loaded`() = runTest {
        val consent = LoadingConsent()
        val sink = RecordingSink()
        val pending = PendingCrashes()
        pending.record(crash("Early"))
        backgroundScope.launch { pending.attach(SinkTelemetry(sink, consent), consent) }
        runCurrent()
        pending.record(crash("Loading"))
        assertTrue(sink.events.isEmpty())

        consent.stored.value = true
        runCurrent()

        assertEquals(2, sink.events.size)
    }

    @Test
    fun `with consent off no crash Event is recorded`() = runTest {
        val sink = RecordingSink()
        val consent = FakeTelemetryConsent(initial = false)
        val pending = PendingCrashes()

        pending.record(crash("Early"))
        pending.attach(SinkTelemetry(sink, consent), consent)
        pending.record(crash("Late"))

        assertTrue(sink.events.isEmpty())
    }

    @Test
    fun `a crash with the same class and top frame is sent once, held or not`() = runTest {
        val pending = PendingCrashes()
        val telemetry = FakeTelemetry()

        repeat(100) { pending.record(crash("TypeError", frame = "    at draw (https://…/app.js:1:2)", caller = it)) }
        pending.record(crash("RangeError"))
        pending.attach(telemetry, FakeTelemetryConsent())
        repeat(100) { pending.record(crash("TypeError", frame = "    at draw (https://…/app.js:1:2)", caller = it)) }
        pending.record(crash("TypeError", frame = "    at open (https://…/app.js:3:4)"))

        assertEquals(listOf("TypeError", "RangeError", "TypeError"), telemetry.crashes.map { it.exceptionClass })
    }

    @Test
    fun `at most 20 crashes are sent a session`() = runTest {
        val telemetry = FakeTelemetry()
        val pending = PendingCrashes().apply { attach(telemetry, FakeTelemetryConsent()) }

        repeat(25) { pending.record(crash("Type$it")) }

        assertEquals((0 until 20).map { "Type$it" }, telemetry.crashes.map { it.exceptionClass })
    }

    @Test
    fun `a crash refused for consent does not count as sent`() = runTest {
        val sink = RecordingSink()
        val consent = FakeTelemetryConsent(initial = false)
        val pending = PendingCrashes().apply { attach(SinkTelemetry(sink, consent), consent) }
        repeat(25) { pending.record(crash("Type$it")) }

        consent.setEnabled(true)
        pending.record(crash("Type0"))

        assertEquals(1, sink.events.size)
    }

    private fun crash(type: String, frame: String, caller: Int = 0) =
        TelemetryCrash(type, "main", "$type\n$frame\n    at run (https://…/app.js:9:$caller)", emptyList())

    private fun crash(type: String) = TelemetryCrash(type, "main", "", emptyList())

    /** Reads as off, and emits nothing, until [stored] is set. */
    private class LoadingConsent : TelemetryConsent {
        val stored = MutableStateFlow<Boolean?>(null)
        override val enabled: Flow<Boolean> = stored.filterNotNull()

        override fun isEnabled(): Boolean = stored.value == true

        override fun setEnabled(enabled: Boolean) {
            stored.value = enabled
        }
    }
}
