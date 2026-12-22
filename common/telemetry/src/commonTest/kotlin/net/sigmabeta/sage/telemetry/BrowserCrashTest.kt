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
        val crash = browserCrash(name = null, stack = null, rejection = true, recentErrors = emptyList())

        assertEquals(TelemetryCrash("UnhandledRejection", "main", "", emptyList()), crash)
    }

    @Test
    fun `an error event without an error object is an Error`() {
        val crash = browserCrash(name = "", stack = null, rejection = false, recentErrors = emptyList())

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
