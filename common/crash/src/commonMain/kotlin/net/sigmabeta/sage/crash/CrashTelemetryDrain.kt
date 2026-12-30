package net.sigmabeta.sage.crash

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.telemetry.Telemetry
import net.sigmabeta.sage.telemetry.TelemetryCrash
import net.sigmabeta.sage.telemetry.TelemetryConsent
import net.sigmabeta.sage.telemetry.containFailure
import net.sigmabeta.sage.telemetry.containNonSuspending
import net.sigmabeta.sage.telemetry.withoutTelemetry
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Sends the crashes of earlier runs as `crash` **Events**: a dying process can't send its own.
 *
 * Each of [sources] has a marker in [storage]: crashes up to that time are dealt with. When [run] finds
 * [consent] on, it moves the marker to the newest crash from before that moment and records every crash
 * after the old marker, oldest first, with its own time. A later crash waits for the next launch.
 *
 * Nothing is sent, and the marker moves to the current time, when:
 * - there is no marker yet, so crashes from before the app had Telemetry are never sent;
 * - [consent] is off, or is turned on again: a JVM can outlive a crash, so one from the time in between
 *   may be there. This is tried again every minute until storage accepts it or the app ends;
 * - the marker is later than now, because the clock was moved back. Without this nothing would be sent until
 *   the old time came round again.
 *
 * In a build that doesn't report ([Telemetry.isReporting]: a dev or malformed version, a build with no
 * endpoint) no crash is even listed, and every marker is cleared. Such a build can share its storage and its
 * crashes with a **Reporting build** (a release or nightly that reports, a One-off Build a Nightly replaces),
 * which would send them under its own version. Without a marker, that build's next launch skips everything so
 * far; a crash of its own among them is lost.
 *
 * A silent build's crash can still be sent as the Reporting build's in two cases:
 * - the silent build ended before its [run] had cleared the marker;
 * - on desktop, both were open at the same time on one data directory. The Reporting one can save a marker after the
 *   silent one cleared it, or write back the one it has in memory, and a later crash of the silent one is then after
 *   that marker. A data directory of its own for the development run avoids this.
 *
 * Two kinds of crash are never sent, not even once the clock has passed their time: one stamped later than
 * now, and one the marker no longer covers after it moved back. Either may have been sent before, or be from
 * a time with consent off. Their times are kept under the marker's key with [SKIPPED_SUFFIX].
 *
 * A crash is sent at most once: nothing is recorded until storage holds the new marker. The price is that
 * a crash is lost, though its file is not, if
 * - the app dies after the marker was saved and before the reporter has written the Event to its queue;
 * - the marker is saved, but later than [LANDING_TIMEOUT]. If it is never saved, the crash is sent by a later
 *   launch;
 * - the source can't read it. The marker passes it all the same, or every launch would fail on it again;
 * - its file is written after a drain listed the files, with an earlier time than one of those.
 *
 * A crash from a time with consent off can still be sent, by a later launch that finds consent on, if the
 * app ended after consent was turned on and before the marker was saved, or if consent was switched off
 * and on so fast that [TelemetryConsent.enabled], which may drop values, never reported the "off".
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
    private val started = MutableStateFlow(false)

    /**
     * Waits for the stored consent, sends what is new, then follows the consent for as long as it can
     * change, so it normally runs until cancelled. In a build that doesn't report it only clears the markers.
     * Launch it once a launch, off the main thread; a second call only logs a warning.
     */
    suspend fun run() = containFailure(hatchet, "crash drain") {
        check(started.compareAndSet(expect = false, update = true)) { "run() was already called" }
        if (telemetry.isReporting) followConsent() else clearMarkers()
    }

    private suspend fun clearMarkers() = coroutineScope {
        sources.forEach { launch { SourceDrain(it).clearMarker() } }
    }

    private suspend fun followConsent() {
        coroutineScope {
            val skips = MutableStateFlow(Skip(at = null))
            var previous: Boolean? = null
            // Never suspends here, so each value [TelemetryConsent.enabled] emits is seen at once.
            consent.enabled.collect { enabled ->
                val at = now()
                if (previous == null) {
                    if (!enabled) skips.value = Skip(at)
                    sources.forEach { launch { SourceDrain(it).run(sendAt = at.takeIf { enabled }, skips) } }
                } else if (enabled && previous == false) {
                    skips.value = Skip(at)
                }
                previous = enabled
            }
            skips.update { it.copy(last = true) }
        }
    }

    /** Crashes up to [at], if there is one, are not to be sent. [last] once consent can't change any more. */
    private data class Skip(val at: Long?, val last: Boolean = false)

    /** One launch's work on [source], one pass at a time. */
    private inner class SourceDrain(private val source: CrashSource) {
        private val markerKey = source.markerKey

        /** The times of crashes that are never sent. Kept here too, since saving them may fail. */
        private var aside = emptySet<Long>()

        /** Keys whose last save failed. Storage may show the new value although it was not written. */
        private val unsaved = mutableSetOf<String>()

        /** Sends once if [sendAt] is set, then makes every one of [skips] stick; a newer one replaces it. */
        suspend fun run(sendAt: Long?, skips: StateFlow<Skip>) {
            if (sendAt != null) attemptWithCrashes { send(it, sendAt) }
            var settled: Long? = null
            while (true) {
                val skip = skips.first { it.at != settled || it.last }
                val at = skip.at
                if (at == null || at == settled) return
                if (attemptWithCrashes { skipThrough(it, at) }) {
                    settled = at
                } else {
                    withTimeoutOrNull(RETRY) { skips.first { it.at != at } }
                }
            }
        }

        /**
         * Leaves the source without a marker, trying again until storage accepts it. A blank one reads as none, and
         * [Storage] can't delete a value.
         */
        suspend fun clearMarker() {
            while (!attempt { (markerKey !in unsaved && marker() == null) || save(markerKey, "") }) delay(RETRY)
        }

        /** Whether [pass] succeeded with the source's crashes; a failure was logged. */
        private suspend fun attemptWithCrashes(pass: suspend (List<DatedCrash>) -> Boolean): Boolean = attempt {
            var crashes = emptyList<DatedCrash>()
            // Not a suspending call, so a CancellationException from it is the source's own failure.
            val listed = containNonSuspending(hatchet, "crash source ($markerKey)") {
                crashes = source.crashes()
            }
            // Before the first read: if that fails, the clock may have passed them at the next try.
            val now = now()
            aside = aside + crashes.map { it.timestampMs }.filter { it > now }
            listed && pass(crashes)
        }

        /**
         * Whether [pass] succeeded; a failure was logged. It gets a coroutine of its own, so that a
         * CancellationException from the storage ends only this attempt.
         */
        private suspend fun attempt(pass: suspend () -> Boolean): Boolean {
            var done = false
            coroutineScope {
                launch {
                    containFailure(hatchet, "crash drain ($markerKey)") { done = pass() }
                }
            }
            return done
        }

        /** Sends the crashes after the marker, up to [at]: later ones may be from a time with consent off. */
        private suspend fun send(crashes: List<DatedCrash>, at: Long): Boolean {
            val marker = marker()
            if (marker == null || marker > at) return skipThrough(crashes, at)
            return setAside(crashes, at, marker) && sendBetween(marker, at, crashes)
        }

        private suspend fun sendBetween(marker: Long, at: Long, crashes: List<DatedCrash>): Boolean {
            val new = crashes.filter { it.timestampMs in marker + 1..at && it.timestampMs !in aside }
                .sortedBy { it.timestampMs }
            // Before the marker is saved, so that the app has less time to end in between.
            val read = new.mapNotNull(::read)
            val saved = new.isEmpty() || save(markerKey, new.last().timestampMs.toString())
            if (saved) read.forEach(telemetry::recordCrash)
            return saved
        }

        /** The crash with its own time, or null if it can't be read; a failure was logged. */
        private fun read(dated: DatedCrash): TelemetryCrash? {
            var crash: TelemetryCrash? = null
            containNonSuspending(hatchet, "crash read ($markerKey)") {
                crash = dated.read().copy(timestamp = Instant.fromEpochMilliseconds(dated.timestampMs))
            }
            return crash
        }

        /** Moves the marker to [at] without sending, back too. */
        private suspend fun skipThrough(crashes: List<DatedCrash>, at: Long): Boolean =
            setAside(crashes, at, marker()) && save(markerKey, at.toString())

        /** Sets aside those of [crashes] that [marker] covers and [at] will not, and saves all that are aside. */
        private suspend fun setAside(crashes: List<DatedCrash>, at: Long, marker: Long?): Boolean {
            val uncovered = crashes.map { it.timestampMs }.filter { marker != null && it in at + 1..marker }
            aside = aside + storedAside() + uncovered
            return aside.isEmpty() || save(markerKey + SKIPPED_SUFFIX, aside.joinToString(","))
        }

        private suspend fun marker(): Long? = storage.savedStringFlow(markerKey).first()?.toLongOrNull()

        private suspend fun storedAside(): List<Long> =
            storage.savedStringFlow(markerKey + SKIPPED_SUFFIX).first().orEmpty()
                .split(',').mapNotNull(String::toLongOrNull)

        /**
         * Saves [value] and waits until storage holds it, since a save returns before it is stored (DataStore)
         * and a backend may only log that it failed. Returns whether it does.
         */
        private suspend fun save(key: String, value: String): Boolean {
            if (key !in unsaved && storage.savedStringFlow(key).first() == value) return true
            unsaved += key
            val landed = containNonSuspending(hatchet, "crash marker save") { storage.saveString(key, value) } &&
                hasLanded(key, value)
            if (landed) unsaved -= key
            return landed
        }

        private suspend fun hasLanded(key: String, value: String): Boolean {
            val landed = withTimeoutOrNull(LANDING_TIMEOUT) { storage.savedStringFlow(key).first { it == value } }
            if (landed == null) {
                hatchet.w("Telemetry crash marker $key was not saved in time; its crashes are not sent now.")
            }
            return landed != null
        }
    }

    private fun now(): Long = clock.now().toEpochMilliseconds()

    companion object {
        /** Follows a source's marker key: the times, comma-separated, of crashes that are never sent. */
        const val SKIPPED_SUFFIX = ".skipped"

        private val LANDING_TIMEOUT = 5.seconds
        private val RETRY = 1.minutes
    }
}
