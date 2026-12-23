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

/**
 * A crash and when it happened; the drain sets the Event's time from [timestampMs].
 *
 * [read] gives the crash, reduced to what may be sent. Most of a source's crashes were sent long ago, so
 * the drain calls it only for one it is about to send, and once: if it fails, that crash is given up. It
 * blocks, as [CrashSource.crashes] does, and is where a source does what costs time.
 */
class DatedCrash(val timestampMs: Long, val read: () -> TelemetryCrash)
