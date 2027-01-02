package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.flow.collectLatest

/**
 * The strip's size while it changes, such as beside an app's bars that slide in or out.
 *
 * Telephoto cancels every pan, fling and gesture when its content changes size. So it, and all of the
 * strip's own rules, keep the size the strip last [settled] at, and the strip is only drawn at the size it
 * has in each frame: see [spotIn]. Turns, flings and gestures go on meanwhile, and nothing is decoded
 * again. Once the size has been still for a moment and nothing else moves, the strip settles at it.
 */
@Stable
internal class StripResize {
    /** The size telephoto and the strip's rules have, or null before the strip is laid out. */
    var settled: IntSize? by mutableStateOf(null)
        private set

    /** The size the strip was last laid out at. */
    var live: IntSize? by mutableStateOf(null)
        private set

    /** Where the strip was before its size began to change, kept until the reader moves it. */
    private var origin: ResizeOrigin? by mutableStateOf(null)

    private var flight: Flight? by mutableStateOf(null)

    private val isUnderWay: Boolean get() = live != settled

    /**
     * Called as the strip is measured at [size], showing [now] with [focused] focused. Returns the size to
     * lay out telephoto at: a strip that shows nothing yet takes [size] at once.
     */
    fun onSized(size: IntSize, now: StripSpot?, focused: PagePosition?): IntSize {
        Snapshot.withoutReadObservation {
            val isShown = settled != null && size.width > 0 && size.height > 0
            if (now == null || focused == null || !isShown) {
                settled = size
                origin = null
                flight = null
            } else if (!isUnderWay && size != settled) {
                origin = originOf(now, focused)
            }
            live = size
        }
        return settled ?: size
    }

    /** Where the strip is drawn in [viewport], when it is at [now] at the settled size. */
    fun spotIn(viewport: Size, now: StripSpot, focused: PagePosition): StripSpot =
        spotIn(viewport, now, focused, flight, origin)

    private fun spotIn(
        viewport: Size,
        now: StripSpot,
        focused: PagePosition,
        flight: Flight?,
        origin: ResizeOrigin?,
    ): StripSpot = when {
        viewport == now.layout.viewport -> now
        flight != null -> flight.spotIn(viewport, now)
        else -> (origin ?: ResizeOrigin.atRest(now, focused)).moved(now, viewport)
    }

    /** The strip starts moving by itself from [now], with [focused] focused, to [target]. Ends with [land]. */
    fun takeOff(now: StripSpot, focused: PagePosition, target: DocumentStripPosition): Flight {
        val to = ResizeOrigin.atRest(StripSpot(now.layout, target.offset, now.top), target.focused)
        return Flight(originOf(now, focused), to).also { flight = it }
    }

    /** [landed] has arrived or was stopped, at [now]. Does nothing once another move has taken over. */
    fun land(landed: Flight, now: StripSpot?) {
        if (flight !== landed) return
        origin = now?.takeIf { isUnderWay }?.let { ResizeOrigin(it) { viewport -> landed.spotIn(viewport, now) } }
        flight = null
    }

    private fun originOf(now: StripSpot, focused: PagePosition): ResizeOrigin {
        val flight = flight
        val origin = origin
        return when {
            isUnderWay -> ResizeOrigin(now) { viewport -> spotIn(viewport, now, focused, flight, origin) }
            origin != null && now.isAt(origin.at) -> origin
            else -> ResizeOrigin.atRest(now, focused)
        }
    }

    /** The strip, which was at [from], is now laid out at the size it had grown or shrunk to, at [to]. */
    fun onSettled(from: StripSpot, to: StripSpot) {
        origin = origin?.takeIf { from.isAt(it.at) }?.from(to)
        flight = null
    }

    /** Other documents are laid out: the strip is at [now], and what it was before means nothing. */
    fun onDocumentsChanged(now: StripSpot?, focused: PagePosition) {
        origin = now?.takeIf { isUnderWay }?.let { ResizeOrigin.atRest(it, focused) }
        flight = null
    }

    /** Nothing is laid out any more. */
    fun reset() {
        settled = null
        live = null
        origin = null
        flight = null
    }

    private data class Status(val live: IntSize?, val settled: IntSize?, val isBusy: Boolean)

    /** Settles at each new size once it has been still for [STILL_MS] while not [isBusy]. Runs as long as shown. */
    suspend fun settleWhenStill(isBusy: () -> Boolean) {
        snapshotFlow { Status(live, settled, isBusy()) }.collectLatest { status ->
            if (status.live == status.settled || status.isBusy) return@collectLatest
            val start = withFrameNanos { it }
            var now = start
            while (now - start < STILL_MS * NANOS_PER_MS) now = withFrameNanos { it }
            settled = status.live
        }
    }

    private companion object {
        const val STILL_MS = 100L
        const val NANOS_PER_MS = 1_000_000L
    }
}

/** The size as the strip's viewport, or null without one. */
internal val StripResize.liveViewport: Size? get() = live?.toSize()
