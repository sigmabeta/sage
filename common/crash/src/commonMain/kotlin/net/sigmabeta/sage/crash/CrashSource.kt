package net.sigmabeta.sage.crash

import net.sigmabeta.sage.telemetry.TelemetryCrash

/** Somewhere [CrashTelemetryDrain] finds crashes from earlier runs. */
interface CrashSource {
    /** The `Storage` key of the newest crash time already handled, in epoch milliseconds. One per source. */
    val markerKey: String

    /**
     * Every crash the source still knows of, in any order, including ones already sent. Blocking; the
     * drain's caller chooses the thread.
     */
    fun crashes(): List<DatedCrash>
}

/** A [crash], reduced to what may be sent, and when it happened. The drain sets the Event's time from it. */
data class DatedCrash(val timestampMs: Long, val crash: TelemetryCrash)
