package net.sigmabeta.sage.analytics.http

/**
 * Where [TelemetryEvent]s go. [record] never suspends and never throws: it encodes the event and
 * enqueues it for a later send. Code that maps its own domain onto telemetry writes into a sink, so
 * it can be tested with a recording fake and no HTTP.
 */
interface TelemetrySink {
    /** Encodes and enqueues [event]. Drops it silently when consent is off or reporting is disabled. */
    fun record(event: TelemetryEvent)
}
