package net.sigmabeta.sage.testing

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import net.sigmabeta.sage.analytics.http.TelemetryEvent
import net.sigmabeta.sage.telemetry.TelemetryAction
import net.sigmabeta.sage.telemetry.TelemetryCrash
import net.sigmabeta.sage.telemetry.TelemetryDetail
import net.sigmabeta.sage.testing.FakeTelemetry.Call
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes

class FakeTelemetryTest {
    @Test
    fun recordsEachCallAsItsTypedValueInOrder() {
        val detail = TelemetryDetail.of(Shape.ROUND)
        val event = TelemetryEvent("import_finished")
        val crash = TelemetryCrash("Type", "main", "stack", emptyList())
        val telemetry = FakeTelemetry()

        telemetry.recordAppOpen()
        telemetry.recordScreenView(Home)
        telemetry.recordError(operation = "Importer")
        telemetry.recordCrash(crash)
        telemetry.recordSearch(resultCount = 4, destination = Home)
        telemetry.recordAction(Shape.ROUND, detail)
        telemetry.record(event)

        assertEquals(
            listOf(
                Call.AppOpen,
                Call.ScreenView(Home),
                Call.Error("Importer"),
                Call.Crash(crash),
                Call.Search(4, Home),
                Call.Action(Shape.ROUND, detail),
                Call.Recorded(event),
            ),
            telemetry.calls,
        )
        assertEquals(listOf<Any>(Home), telemetry.screenViews)
        assertEquals(listOf(crash), telemetry.crashes)
    }

    @Test
    fun aSilentBuildsTelemetryRefusesErrorsAndCrashes() {
        val crash = TelemetryCrash("Type", "main", "stack", emptyList())

        val accepted = listOf(FakeTelemetry(), FakeTelemetry(isReporting = false)).map {
            listOf(it.isReporting, it.recordError("Importer"), it.recordCrash(crash))
        }

        assertEquals(listOf(listOf(true, true, true), listOf(false, false, false)), accepted)
    }

    @Test
    fun consentKeepsWhatWasSetAndEveryWrite() = runTest {
        val consent = FakeTelemetryConsent(initial = true)

        consent.setEnabled(true)
        consent.setEnabled(false)

        assertFalse(consent.isEnabled())
        assertFalse(consent.stored)
        assertFalse(consent.enabled.first())
        assertEquals(listOf(true, false), consent.setEnabledCalls)
    }

    @Test
    fun consentIsOffAndSilentUntilItHasLoaded() = runTest {
        listOf(true, false).forEach { initial ->
            val consent = FakeTelemetryConsent(initial, loaded = false)
            assertFalse(consent.isEnabled())
            assertNull(withTimeoutOrNull(1.minutes) { consent.enabled.first() })

            consent.finishLoading()

            assertEquals(initial, consent.isEnabled())
            assertEquals(initial, consent.enabled.first())
        }
    }

    private data object Home

    private enum class Shape(override val wireName: String) : TelemetryAction {
        ROUND("round"),
    }
}
