package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.testing.FakeTelemetry
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.RoutedHatchet
import net.sigmabeta.sage.logging.Severity
import net.sigmabeta.sage.testing.LogEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TelemetryHatchetTest {
    private val logged = mutableListOf<LogEntry>()
    private val platform = RoutedHatchet(tag = "Importer", thread = "main") { severity, message ->
        // RoutedHatchet prefixes each line with "<thread> || "; compare the message itself.
        logged += LogEntry(severity, message.substringAfter(" || "))
    }
    private val telemetry = FakeTelemetry()
    private val forwarder = TelemetryErrorForwarder().apply { attach(telemetry) }
    private val hatchet: Hatchet = TelemetryHatchet(platform, forwarder)

    @Test
    fun `every call reaches the platform logger unchanged`() {
        hatchet.v("v")
        hatchet.d("d")
        hatchet.i("i")
        hatchet.w("w")
        hatchet.e("e")
        hatchet.log(Severity.ASSERT, "a")

        assertEquals(
            listOf(
                LogEntry(Severity.VERBOSE, "v"),
                LogEntry(Severity.DEBUG, "d"),
                LogEntry(Severity.INFO, "i"),
                LogEntry(Severity.WARN, "w"),
                LogEntry(Severity.ERROR, "e"),
                LogEntry(Severity.ASSERT, "a"),
            ),
            logged,
        )
        assertEquals(listOf("e", "a"), hatchet.recentErrors.map { it.message })
    }

    @Test
    fun `only errors become error Events, named by tag`() {
        hatchet.w("Slow read of /home/alice/notes.txt")
        hatchet.e("Failed to read /home/alice/notes.txt")

        assertEquals(
            listOf<FakeTelemetry.Call>(FakeTelemetry.Call.Error("Importer")),
            telemetry.calls,
        )
    }

    @Test
    fun `an error with the same text is sent once per session`() {
        hatchet.e("Failed to read /home/alice/notes.txt")
        hatchet.e("Failed to read /home/alice/notes.txt")
        hatchet.e("Failed to read /home/alice/other.txt")

        assertEquals(1, telemetry.calls.size)
        // The platform logger still sees every one.
        assertEquals(3, logged.size)
    }

    @Test
    fun `two different messages from the same operation send one Event`() {
        hatchet.e("Aa")
        hatchet.e("BB")

        assertEquals(listOf<FakeTelemetry.Call>(FakeTelemetry.Call.Error("Importer")), telemetry.calls)
    }

    @Test
    fun `two operations send two Events`() {
        hatchet.e("Failed to read /home/alice/notes.txt")
        val scanner = RoutedHatchet(tag = "Scanner", thread = "main") { _, _ -> }
        TelemetryHatchet(scanner, forwarder).log(Severity.ASSERT, "Lost contact with 192.168.1.20")

        assertEquals(
            listOf<FakeTelemetry.Call>(
                FakeTelemetry.Call.Error("Importer"),
                FakeTelemetry.Call.Error("Scanner"),
            ),
            telemetry.calls,
        )
    }

    @Test
    fun `at most 20 error Events are sent per session`() {
        repeat(25) { index ->
            val logger = RoutedHatchet(tag = "Tag$index", thread = "main") { _, _ -> }
            TelemetryHatchet(logger, forwarder).e("Failure number $index")
        }

        assertEquals(20, telemetry.calls.size)
        assertEquals(20, telemetry.calls.map { (it as FakeTelemetry.Call.Error).operation }.toSet().size)
    }

    @Test
    fun `an error logged while an error Event is recorded makes no Event of its own`() {
        val forwarder = TelemetryErrorForwarder()
        // A second tag, so only the re-entrancy rule can hold it back, not the once-per-operation one.
        val queueLogger = RoutedHatchet(tag = "Queue", thread = "main") { severity, message ->
            logged += LogEntry(severity, message.substringAfter(" || "))
        }
        val reentrant = object : Telemetry by telemetry {
            override fun recordError(operation: String): Boolean {
                TelemetryHatchet(queueLogger, forwarder).e("Failed to queue the error")
                return telemetry.recordError(operation)
            }
        }
        forwarder.attach(reentrant)

        TelemetryHatchet(platform, forwarder).e("Import failed")

        assertEquals(listOf<FakeTelemetry.Call>(FakeTelemetry.Call.Error("Importer")), telemetry.calls)
        assertEquals(listOf("Import failed", "Failed to queue the error"), logged.map { it.message })
    }

    @Test
    fun `the reporter's view logs to the platform without making Events`() {
        val reporterHatchet = hatchet.withoutTelemetry()

        reporterHatchet.e("Telemetry send failed: 503")

        assertTrue(telemetry.calls.isEmpty())
        assertEquals(listOf(LogEntry(Severity.ERROR, "Telemetry send failed: 503")), logged)
        assertEquals(platform, reporterHatchet)
    }

    @Test
    fun `errors logged before telemetry is attached are not sent`() {
        val forwarder = TelemetryErrorForwarder()
        val hatchet = TelemetryHatchet(platform, forwarder)

        hatchet.e("Too early")
        forwarder.attach(telemetry)
        hatchet.e("On time")

        assertEquals(listOf<FakeTelemetry.Call>(FakeTelemetry.Call.Error("Importer")), telemetry.calls)
    }

    @Test
    fun `with consent off no error Event is recorded`() {
        val sink = RecordingSink()
        val forwarder = TelemetryErrorForwarder().apply {
            attach(SinkTelemetry(sink, FakeTelemetryConsent(initial = false)))
        }

        TelemetryHatchet(platform, forwarder).e("Import failed")

        assertTrue(sink.events.isEmpty())
    }

    @Test
    fun `errors dropped while consent is off use up neither their operation nor the cap`() {
        val sink = RecordingSink()
        val consent = FakeTelemetryConsent(initial = false)
        val forwarder = TelemetryErrorForwarder().apply { attach(SinkTelemetry(sink, consent)) }
        fun fail(tag: String) =
            TelemetryHatchet(RoutedHatchet(tag = tag, thread = "main") { _, _ -> }, forwarder).e("Failed")
        repeat(25) { fail("Tag$it") }

        consent.setEnabled(true)
        repeat(20) { fail("Tag$it") }

        assertEquals(20, sink.events.size)
    }
}
