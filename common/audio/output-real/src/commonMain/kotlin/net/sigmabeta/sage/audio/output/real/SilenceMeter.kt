package net.sigmabeta.sage.audio.output.real

import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Counts the silence one stream adds to what its renderer produced, and warns when it keeps growing.
 *
 * Two things add silence: a render that returns fewer frames than asked ([shortfallFrames]), and a
 * render that comes so late that the platform found nothing to play ([underrunFrames]).
 *
 * Short renders are normal while a stream primes and while the source catches up after a start, a
 * resume or a flush, so [restarted] opens a span that is not counted: the priming frames, and then
 * the renders up to the first full one. That second part is limited to [SETTLING_MILLIS] of audio, so
 * a source that never fills a window is still counted.
 *
 * Every function belongs to the stream's render thread, [warn] included; the platform's real-time
 * callback never comes here. The two counts may be read from any thread.
 */
internal class SilenceMeter(
    private val sampleRate: Int,
    private val timeSource: TimeSource,
    private val warn: (String) -> Unit,
) {
    @Volatile
    var shortfallFrames = 0L
        private set

    @Volatile
    var underrunFrames = 0L
        private set

    private var primingFramesLeft = 0
    private var settlingFramesLeft = 0

    /** The platform's own underrun total when it was last looked at. */
    private var underrunsSeen = 0L

    private var windowStart: TimeMark = timeSource.markNow()
    private var silenceAtWindowStart = 0L
    private var warnedInWindow = false

    /** The stream started, resumed or was flushed, and renders [primingFrames] ahead before it is steady. */
    fun restarted(primingFrames: Int) {
        primingFramesLeft = primingFrames
        settlingFramesLeft = framesIn(SETTLING_MILLIS).toInt()
    }

    /** The renderer was asked for [frames] frames and wrote [written], already clamped to `0..frames`. */
    fun rendered(frames: Int, written: Int) {
        when {
            primingFramesLeft > 0 -> primingFramesLeft -= frames
            written >= frames -> settlingFramesLeft = 0
            settlingFramesLeft > 0 -> settlingFramesLeft -= frames
            else -> shortfallFrames += frames - written
        }
    }

    /** Counts what the platform's underrun [total] grew by since it was last looked at. */
    fun underrunsReported(total: Long) {
        if (total > underrunsSeen) underrunFrames += total - underrunsSeen
        underrunsSeen = total
    }

    /** Leaves out what the platform's underrun [total] grew by: a pause or a flush emptied the stream. */
    fun underrunsIgnored(total: Long) {
        underrunsSeen = total
    }

    /**
     * Warns as soon as [WARNING_THRESHOLD_MILLIS] of silence was added within [WARNING_INTERVAL], and
     * then not again until that long has passed. Less than that is a hiccup, which only the counts show.
     */
    fun warnIfGrowing() {
        val elapsed = windowStart.elapsedNow()
        val isWindowOver = elapsed >= WARNING_INTERVAL
        if (warnedInWindow && !isWindowOver) return
        val silence = shortfallFrames + underrunFrames
        val added = silence - silenceAtWindowStart
        val isGrowing = added >= framesIn(WARNING_THRESHOLD_MILLIS)
        if (isGrowing) {
            warn(
                "The renderer is not keeping up: ${added * MILLIS_PER_SECOND / sampleRate} ms of silence added " +
                    "in the last ${elapsed.inWholeMilliseconds} ms. Since the stream opened, renders " +
                    "returned $shortfallFrames frames too few and came $underrunFrames frames too late.",
            )
        }
        if (isGrowing || isWindowOver) {
            warnedInWindow = isGrowing
            silenceAtWindowStart = silence
            windowStart = timeSource.markNow()
        }
    }

    private fun framesIn(millis: Long): Long = sampleRate * millis / MILLIS_PER_SECOND

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
        const val SETTLING_MILLIS = 500L

        /** With [WARNING_INTERVAL], a stream that is silent for a fortieth of the time. */
        const val WARNING_THRESHOLD_MILLIS = 250L
        val WARNING_INTERVAL = 10.seconds
    }
}
