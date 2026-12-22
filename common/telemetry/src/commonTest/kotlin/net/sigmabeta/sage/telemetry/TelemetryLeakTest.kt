package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.logging.RoutedHatchet
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** No free text leaves the device: whatever a logged error says, its `error` Event carries none of it. */
class TelemetryLeakTest {
    private val sink = RecordingSink()
    private val telemetry = SinkTelemetry(sink, FakeTelemetryConsent(initial = true))

    @Test
    fun `an error Event carries none of the logged text`() {
        val platform = RoutedHatchet(tag = "Importer", thread = "main") { _, _ -> }
        val forwarder = TelemetryErrorForwarder().apply { attach(telemetry) }

        TelemetryHatchet(platform, forwarder).e(SECRET_TEXT)

        assertEquals(listOf("error"), sink.events.map { it.name })
        sink.events.forEach { event ->
            event.attributes.forEach { (name, value) ->
                assertTrue("Secret" !in value.toString(), "${event.name}.$name leaks: $value")
            }
        }
    }

    private companion object {
        const val SECRET_TEXT = "Failed to load Secret Title from /documents/Some Folder/01 Secret Title.txt " +
            "(content://com.android.externalstorage.documents/tree/primary%3ASecret) for a@b.c"
    }
}
