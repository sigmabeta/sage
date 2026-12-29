package net.sigmabeta.sage.ui.perf

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.RoutedHatchet
import net.sigmabeta.sage.logging.Severity
import net.sigmabeta.sage.telemetry.TelemetryErrorForwarder
import net.sigmabeta.sage.telemetry.TelemetryHatchet
import net.sigmabeta.sage.testing.FakeTelemetry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration

@OptIn(ExperimentalTestApi::class)
class LoggingTelemetryTest {
    private val telemetry = FakeTelemetry()
    private val logged = mutableListOf<Pair<Int, String>>()
    private val platform = RoutedHatchet(tag = "Perf", thread = "main") { severity, message ->
        logged += severity to message.substringAfter(" || ")
    }
    private val hatchet: Hatchet = TelemetryHatchet(
        platform,
        TelemetryErrorForwarder().apply { attach(telemetry) },
    )

    @Test
    fun `a screen above the error threshold logs a warning saying so and sends no error Event`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalLogger provides hatchet) {
                WithMeasurementScreen(
                    title = "Library",
                    warningThreshold = Duration.ZERO,
                    errorThreshold = Duration.ZERO,
                ) {}
            }
        }
        waitForIdle()

        assertTrue(telemetry.calls.isEmpty(), "a slow screen sent ${telemetry.calls}")
        val (severity, message) = logged.single()
        assertEquals(Severity.WARN, severity)
        assertTrue(message.startsWith("Composing screen with title: Library took "), message)
        assertTrue(message.endsWith(", exceeding the error threshold of 0s."), message)
    }

    @Test
    fun `a component above the error threshold logs a warning saying so and sends no error Event`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalLogger provides hatchet) {
                WithMeasurementComponent(
                    name = "Artwork",
                    warningThreshold = Duration.ZERO,
                    errorThreshold = Duration.ZERO,
                ) {}
            }
        }
        waitForIdle()

        assertTrue(telemetry.calls.isEmpty(), "a slow component sent ${telemetry.calls}")
        val (severity, message) = logged.single()
        assertEquals(Severity.WARN, severity)
        assertTrue(message.startsWith("Composing component with name: Artwork took "), message)
        assertTrue(message.endsWith(", exceeding the error threshold of 0s."), message)
    }
}
