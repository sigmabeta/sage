package net.sigmabeta.sage.crash

import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.telemetry.Telemetry
import net.sigmabeta.sage.telemetry.TelemetryConsent
import net.sigmabeta.sage.telemetry.containFailure
import net.sigmabeta.sage.telemetry.containNonSuspending
import net.sigmabeta.sage.telemetry.withoutTelemetry
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Sends the crashes of earlier runs as `crash` **Events**: a dying process can't send its own.
 *
 * Each of [sources] has a marker in [storage]: crashes up to that time are dealt with. [run] moves it to the
 * source's newest crash and records every crash after the old marker, oldest first, with its own time.
 *
 * Nothing is sent, and the marker moves to the current time, when:
 * - there is no marker yet, so crashes from before the app had Telemetry are never sent;
 * - [consent] is off, or is turned on again: a JVM can outlive a crash, so one from the time in between
 *   may be there;
 * - the marker is later than now, because the clock was moved back. Without this nothing would be sent until
 *   the old time came round again.
 *
 * A crash stamped later than now is never sent, not even once its time has come: it may have been sent
 * before the clock moved, or be from a time with consent off. Its time is kept under the marker's key with
 * [SKIPPED_SUFFIX].
 *
 * A crash is sent at most once: nothing is recorded until storage holds the new marker. The price is that
 * a crash is lost, though its file is not, if
 * - the app dies after the marker was saved and before the reporter has written the Event to its queue;
 * - the marker is saved, but later than [LANDING_TIMEOUT]. If it is never saved, the crash is sent by a later
 *   launch;
 * - its file is written after a drain listed the files, with an earlier time than one of those.
 *
 * Sources are only read, never changed. A failure in one is logged and leaves the others alone.
 */
class CrashTelemetryDrain(
    private val sources: Set<CrashSource>,
    private val storage: Storage,
    private val consent: TelemetryConsent,
    private val telemetry: Telemetry,
    hatchet: Hatchet,
    private val clock: Clock = Clock.System,
) {
    private val hatchet = hatchet.withoutTelemetry()

    /**
     * Waits for the stored consent, sends what is new, then follows the consent for as long as it can
     * change, so it normally runs until cancelled. Launch it once a launch, off the main thread.
     */
    suspend fun run() = containFailure(hatchet, "crash drain") {
        coroutineScope {
            var previous: Boolean? = null
            var work: Job? = null
            // Never suspends here, so no change of consent is missed while an earlier one is worked on.
            consent.enabled.collect { enabled ->
                val at = now()
                val earlier = work
                if (previous == null) {
                    work = launch { forEachSource { settle(it, at, send = enabled) } }
                } else if (enabled && previous == false) {
                    work = launch {
                        earlier?.join()
                        forEachSource { skipThrough(it, at) }
                    }
                }
                previous = enabled
            }
        }
    }

    // Each in a coroutine of its own, so a CancellationException from one source's work ends only that.
    private suspend fun forEachSource(work: suspend (CrashSource) -> Unit) = coroutineScope {
        sources.forEach { source -> launch { work(source) }.join() }
    }

    /** Settles [source] without sending, however long storage takes to accept it. */
    private suspend fun skipThrough(source: CrashSource, at: Long) {
        var wait = FIRST_RETRY
        while (!settle(source, at, send = false)) {
            delay(wait)
            wait = minOf(wait * 2, LAST_RETRY)
        }
    }

    /** Returns whether it is done; if not, storage or the source failed, which was logged. */
    private suspend fun settle(source: CrashSource, at: Long, send: Boolean): Boolean {
        var done = false
        containFailure(hatchet, "crash drain (${source.markerKey})") {
            var crashes = emptyList<DatedCrash>()
            // Not a suspending call, so a CancellationException from it is the source's own failure.
            val listed = containNonSuspending(hatchet, "crash source (${source.markerKey})") {
                crashes = source.crashes()
            }
            done = listed && settle(source.markerKey, crashes, at, send)
        }
        return done
    }

    private suspend fun settle(key: String, crashes: List<DatedCrash>, at: Long, send: Boolean): Boolean {
        val now = now()
        val marker = storage.savedStringFlow(key).first()?.toLongOrNull()
        val skipped = skipped(key)
        val allSkipped = skipped + crashes.map { it.timestampMs }.filter { it > now }
        if (allSkipped != skipped && !save(key + SKIPPED_SUFFIX, allSkipped.joinToString(","))) return false

        val new = if (send && marker != null && marker <= now) {
            crashes.filter { it.timestampMs > marker && it.timestampMs !in allSkipped }.sortedBy { it.timestampMs }
        } else {
            null
        }
        val through = if (new == null) {
            maxOf(at, marker?.takeIf { it <= now } ?: 0L)
        } else {
            new.lastOrNull()?.timestampMs ?: marker
        }
        val saved = through == marker || save(key, through.toString())
        if (saved) new?.forEach(::record)
        return saved
    }

    private suspend fun skipped(key: String): Set<Long> =
        storage.savedStringFlow(key + SKIPPED_SUFFIX).first().orEmpty()
            .split(',').mapNotNull(String::toLongOrNull).toSet()

    /**
     * Saves [value] and waits until storage holds it, since a save returns before it is stored (DataStore)
     * and a backend may only log that it failed. Returns whether it does.
     */
    private suspend fun save(key: String, value: String): Boolean {
        if (!containNonSuspending(hatchet, "crash marker save") { storage.saveString(key, value) }) return false
        val landed = withTimeoutOrNull(LANDING_TIMEOUT) { storage.savedStringFlow(key).first { it == value } } != null
        if (!landed) hatchet.w("Telemetry crash marker $key was not saved in time; its crashes are not sent now.")
        return landed
    }

    private fun record(dated: DatedCrash) {
        telemetry.recordCrash(dated.crash.copy(timestamp = Instant.fromEpochMilliseconds(dated.timestampMs)))
    }

    private fun now(): Long = clock.now().toEpochMilliseconds()

    companion object {
        /** Follows a source's marker key: the times, comma-separated, of crashes that are never sent. */
        const val SKIPPED_SUFFIX = ".skipped"

        private val LANDING_TIMEOUT = 5.seconds
        private val FIRST_RETRY = 1.minutes
        private val LAST_RETRY = 1.hours
    }
}
