package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.logging.RoutedHatchet
import net.sigmabeta.sage.testing.FakeTelemetry
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import org.w3c.dom.events.Event
import org.w3c.dom.events.EventTarget
import kotlin.test.Test
import kotlin.test.assertEquals

/** Runs under Node, which has `EventTarget` and `Event` but no `window`. */
class BrowserCrashListenersTest {
    private val page = js("new EventTarget()").unsafeCast<EventTarget>()
    private val telemetry = FakeTelemetry()

    @Test
    fun anUncaughtErrorIsRecordedWithoutItsMessage() = runTest {
        listen()

        dispatch("error", "error", failure("TypeError"))

        assertEquals(listOf(crash("TypeError", STACK)), telemetry.crashes)
    }

    @Test
    fun anErrorEventWithoutAnErrorIsAnError() = runTest {
        listen()

        dispatch("error", "error", null)

        assertEquals(listOf(crash("Error", "")), telemetry.crashes)
    }

    @Test
    fun aRejectionIsNamedAfterItsErrorAndOtherwiseUnhandledRejection() = runTest {
        listen()

        dispatch("unhandledrejection", "reason", failure("RangeError"))
        dispatch("unhandledrejection", "reason", "Secret Title")
        dispatch("unhandledrejection", "reason", js("({name: 'Secret'})"))
        dispatch("unhandledrejection", "reason", null)

        assertEquals(
            listOf(
                crash("RangeError", STACK),
                crash("UnhandledRejection", ""),
                crash("UnhandledRejection", ""),
                crash("UnhandledRejection", ""),
            ),
            telemetry.crashes,
        )
    }

    private suspend fun listen() {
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
        const val STACK = "Error\n    at open (https://…/app.js:1:2)"
    }
}
