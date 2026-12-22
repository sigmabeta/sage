package net.sigmabeta.sage.crash

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.telemetry.Telemetry
import net.sigmabeta.sage.telemetry.TelemetryConsent
import net.sigmabeta.sage.telemetry.containFailure
import net.sigmabeta.sage.telemetry.withoutTelemetry
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Sends the crashes of earlier runs as `crash` **Events**: a dying process can't send its own.
 *
 * Each of [sources] has a marker in [storage], the time of the newest crash already handled. [drain]
 * moves it to the source's newest crash, then records every crash after the old marker, oldest first,
 * with the crash's own time.
 *
 * - The first drain only sets the marker, so crashes from before the app had Telemetry are never sent.
 * - The marker moves while [consent] is off too, so a crash from that time is never sent later.
 * - A crash is sent at most once. Nothing is recorded until storage holds the new marker; if it can't be
 *   saved, the crashes wait for the next launch. The price is a crash lost if the app dies after the
 *   marker was saved and before the reporter has written the Event to its queue.
 *
 * Sources are only read, never changed. A failure in one is logged and leaves the others alone.
 */
class CrashTelemetryDrain(
    private val sources: Set<CrashSource>,
    private val storage: Storage,
    private val consent: TelemetryConsent,
    private val telemetry: Telemetry,
    hatchet: Hatchet,
) {
    private val hatchet = hatchet.withoutTelemetry()
    private val draining = Mutex()

    /** Waits for the stored consent, then sends what is new. Call it once a launch, off the main thread. */
    suspend fun drain() = draining.withLock {
        containFailure(hatchet, "crash drain") {
            val enabled = consent.enabled.first()
            sources.forEach { source ->
                containFailure(hatchet, "crash drain (${source.markerKey})") { drain(source, enabled) }
            }
        }
    }

    private suspend fun drain(source: CrashSource, enabled: Boolean) {
        val marker = storage.savedStringFlow(source.markerKey).first()?.toLongOrNull()
        val crashes = source.crashes()
        val through = maxOf(marker ?: 0L, crashes.maxOfOrNull { it.timestampMs } ?: 0L)
        if (through == marker) return

        storage.saveString(source.markerKey, through.toString())
        if (marker == null || !enabled) return

        if (hasLanded(source.markerKey, through.toString())) {
            crashes.filter { it.timestampMs > marker }.sortedBy { it.timestampMs }.forEach(::record)
        } else {
            hatchet.w("Telemetry crash marker ${source.markerKey} was not saved; its crashes are not sent now.")
        }
    }

    // A save returns before it is stored (DataStore), and a backend may only log that it failed.
    private suspend fun hasLanded(key: String, value: String): Boolean =
        withTimeoutOrNull(LANDING_TIMEOUT) { storage.savedStringFlow(key).first { it == value } } != null

    private fun record(dated: DatedCrash) =
        telemetry.recordCrash(dated.crash.copy(timestamp = Instant.fromEpochMilliseconds(dated.timestampMs)))

    private companion object {
        val LANDING_TIMEOUT = 5.seconds
    }
}
