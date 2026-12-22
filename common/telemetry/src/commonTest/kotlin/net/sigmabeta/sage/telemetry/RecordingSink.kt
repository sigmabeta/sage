package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.analytics.http.TelemetryEvent
import net.sigmabeta.sage.analytics.http.TelemetrySink

/** A [TelemetrySink] that keeps every event, in order. */
internal class RecordingSink : TelemetrySink {
    val events = mutableListOf<TelemetryEvent>()

    override fun record(event: TelemetryEvent) {
        events += event
    }
}
