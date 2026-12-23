package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.logging.RoutedHatchet
import net.sigmabeta.sage.testing.FakeTelemetry
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import org.w3c.dom.events.Event
import org.w3c.dom.events.EventTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Runs under Node, which has `EventTarget` and `Event` but no `window`. */
class BrowserCrashListenersTest {
    private var page = newPage()
    private val telemetry = FakeTelemetry()

    @Test
    fun anUncaughtErrorIsRecordedWithoutItsMessage() = runTest {
        listen()

        dispatch("error", "error", failure("TypeError"))

        assertEquals(listOf(crash("TypeError", "TypeError$FRAME")), telemetry.crashes)
    }

    @Test
    fun anErrorEventWithoutAnErrorIsAnError() = runTest {
        listen()

        dispatch("error", "error", null)

        assertEquals(listOf(crash("Error", "")), telemetry.crashes)
    }

    @Test
    fun aRejectionIsNamedAfterItsError() = runTest {
        listen()

        dispatch("unhandledrejection", "reason", failure("RangeError"))

        assertEquals(listOf(crash("RangeError", "RangeError$FRAME")), telemetry.crashes)
    }

    @Test
    fun nothingIsReadFromAThrownValueThatIsNotAnError() = runTest {
        val thrown = listOf<dynamic>(
            "Alice",
            null,
            js("({name: 'Alice'})"),
            js("({stack: 'Alice'})"),
            js("({name: 'Alice', message: '', stack: 'Alice\\n    at open (https://app.example.org/app.js:1:2)'})"),
        )
        // Each on a fresh page: equal crashes are sent once.
        for (value in thrown) {
            listen()
            dispatch("error", "error", value)
            dispatch("unhandledrejection", "reason", value)
        }

        assertEquals(
            thrown.flatMap { listOf(crash("Error", ""), crash("UnhandledRejection", "")) },
            telemetry.crashes,
        )
    }

    @Test
    fun aKotlinExceptionKeepsItsTypeAndFramesAndNoMessage() = runTest {
        listen()

        val message = "Secret Title\n    at Secret (https://a.example.org/b.js:1:2)"
        dispatch("error", "error", IllegalStateException(message))

        val crash = telemetry.crashes.single()
        assertEquals("IllegalStateException", crash.exceptionClass)
        assertEquals("IllegalStateException", crash.stack.lines().first())
        assertTrue("Secret" !in crash.toString(), crash.toString())
    }

    @Test
    fun anErrorWhoseMessageWasSetAfterItWasMadeKeepsItsFrames() = runTest {
        listen()
        val error: dynamic = js("new Error()")
        // As Chrome prints it when the error is made. The test runner formats stacks itself, so its own won't do.
        error.stack = "Error\n    at open (https://app.example.org/app.js:1:2)"
        error.message = "Secret Title"

        dispatch("error", "error", error)

        assertEquals(listOf(crash("Error", "Error$FRAME")), telemetry.crashes)
    }

    private fun newPage() = js("new EventTarget()").unsafeCast<EventTarget>()

    private suspend fun listen() {
        page = newPage()
        val crashes = PendingCrashes()
        val hatchet = RoutedHatchet(tag = "Importer", thread = "js") { _, _ -> }
        hatchet.e("Could not open Secret Title")
        installCrashListeners(page, crashes, hatchet)
        crashes.attach(telemetry, FakeTelemetryConsent())
    }

    private fun crash(type: String, stack: String) = TelemetryCrash(type, "main", stack, listOf("Importer"))

    private fun failure(name: String): dynamic {
        val error: dynamic = js("new Error('Secret Title')")
        error.name = name
        error.stack = "Error: Secret Title\n    at open (https://app.example.org/app.js:1:2)"
        return error
    }

    private fun dispatch(type: String, property: String, value: dynamic) {
        val event = Event(type)
        event.asDynamic()[property] = value
        page.dispatchEvent(event)
    }

    private companion object {
        const val FRAME = "\n    at open (https://…/app.js:1:2)"
    }
}
