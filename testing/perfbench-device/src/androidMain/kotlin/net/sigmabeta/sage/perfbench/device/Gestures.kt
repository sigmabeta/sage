package net.sigmabeta.sage.perfbench.device

import android.graphics.Rect
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import java.util.regex.Pattern

private const val SCROLL_DP_PER_SECOND = 1_200f
private const val GESTURE_ATTEMPTS = 3
private const val GESTURE_MARGIN_DIVISOR = 10
private val ANY_TEXT: Pattern = Pattern.compile(".+")

/**
 * Settled, no-fling scroll gestures and position checks, bound to one [MacrobenchmarkScope].
 *
 * Each stroke is a `UiObject2.scroll`: a constant-speed drag that holds still before lifting, so the
 * release has no velocity and the list does not fling. `device.drag` moves in a few steps and lifts
 * at full speed, so the list flings and the next drag catches it at a random offset (frame counts
 * for one commit varied by up to 45% between nightlies). A fling is no better: it waits for
 * accessibility scroll events, so at the end of a screen it times out without moving the list.
 */
class Gestures(
    private val scope: MacrobenchmarkScope,
    private val finder: ScrollerFinder = ScrollerFinder.Default,
) {
    private val device: UiDevice get() = scope.device

    /** One stroke's speed in pixels per second on this device. */
    private val speed: Int by lazy {
        val density = InstrumentationRegistry.getInstrumentation().context.resources.displayMetrics.density
        (SCROLL_DP_PER_SECOND * density).toInt()
    }

    /** One no-fling [stroke] on a freshly resolved [scroller], then waits for the screen to settle. */
    fun stroke(scroller: ScrollerKind, stroke: Stroke) {
        withScroller(scroller) { it.scroll(stroke.direction.toDirection(), stroke.percent, speed) }
        device.waitForIdle()
    }

    /** Where [scroller] is now. Fails when it shows nothing to read, since then no position could be checked. */
    fun position(scroller: ScrollerKind): Position = withScroller(scroller) { positionOf(it, scroller) }

    /**
     * Where [scroller] is once it holds still: polls [position] until a [SettleTracker] reports no
     * change for its quiet time. Each change seen is logged under [where], so a run shows what was
     * still moving; on a timeout the failure names the last two distinct positions.
     *
     * A read straight after a stroke can mix frames: the accessibility tree updates a scroller's
     * bounds and its children's at different times, so one read put a row's cards 536 px below
     * the row they sit in.
     */
    fun settledPosition(scroller: ScrollerKind, where: String): Position {
        val clockStart = System.nanoTime()
        val tracker = SettleTracker(startMs = 0)
        while (true) {
            val reading = runCatching { position(scroller) }.getOrNull()
            val step = tracker.observe(elapsedMillis(clockStart), reading)
            step.change?.let { logInfo("$BENCH_LABEL settle $where $it") }
            when (val state = step.state) {
                SettleState.Settled -> return checkNotNull(reading)

                SettleState.Waiting -> Thread.sleep(SettleTracker.SETTLE_POLL_MS)

                is SettleState.TimedOut -> error(
                    "Screen '$where' kept changing for ${SettleTracker.SETTLE_TIMEOUT_MS} ms and never " +
                        "held still for ${SettleTracker.SETTLE_QUIET_MS} ms: " +
                        if (state.last != null && state.previous != null) {
                            positionDiff(state.previous, state.last)
                        } else {
                            "no readable position"
                        },
                )
            }
        }
    }

    /**
     * Fails unless [scroller] shows exactly what it showed at [start]: the same texts at the same
     * offsets. A read that disagrees is retaken once the scroller has settled, so a list still
     * settling from the last stroke is not mistaken for one that drifted. Keeps the screen the check
     * disagreed with, like a missed landing does. An empty [start] has nothing to compare: logged, not
     * failed.
     */
    fun checkReturned(scroller: ScrollerKind, what: String, start: Position, whenChecked: String) {
        if (start.isEmpty()) {
            logInfo("$BENCH_LABEL position $what showed no whole label at the start, nothing to compare $whenChecked")
            return
        }
        var now = position(scroller)
        if (now != start) now = settledPosition(scroller, what)
        if (now != start) keepFailureArtifacts(device, "position")
        checkReturned(what, start, now, whenChecked)
    }

    /**
     * Strokes [scroller] [direction]-ward and back [cycles] times (see [outAndBack]) as a fixed
     * workload: the same strokes from the same offset every pass, failing rather than recording a
     * different workload if a cycle does not end where it started. Vertical lists use the default
     * direction; for a horizontal pager pass [pages] strokes per cycle.
     */
    fun cycle(
        scroller: ScrollerKind,
        cycles: Int,
        what: String,
        direction: StrokeDirection = scroller.towardEnd,
        pages: Int = 1,
        outPercent: Float = DEFAULT_OUT_PERCENT,
        returnPercent: Float = DEFAULT_RETURN_PERCENT,
    ) {
        val start = settledPosition(scroller, what)
        val strokes = outAndBack(direction, pages, outPercent, returnPercent)
        repeat(cycles) { cycle ->
            strokes.forEach { stroke(scroller, it) }
            checkReturned(scroller, what, start, "after cycle ${cycle + 1} of $cycles")
        }
    }

    /**
     * Runs [gesture] on a freshly resolved scroller, retrying if the node detached between lookup and
     * gesture. A lazy list recomposes as it settles, so a node found a moment earlier can go stale
     * before the gesture reads its bounds.
     */
    internal fun <T> withScroller(kind: ScrollerKind, gesture: (UiObject2) -> T): T {
        var lastStale: StaleObjectException? = null
        repeat(GESTURE_ATTEMPTS) {
            try {
                val scroller = finder.find(device, kind)
                val margin = device.displayWidth / GESTURE_MARGIN_DIVISOR
                // Keep strokes off the edges, where the system gesture zones are. A row is too short
                // for vertical margins and only needs horizontal ones.
                val bounds = scroller.visibleBounds
                if (bounds.height() > bounds.width()) {
                    scroller.setGestureMargin(margin)
                } else {
                    scroller.setGestureMargins(margin, 0, margin, 0)
                }
                return gesture(scroller)
            } catch (stale: StaleObjectException) {
                lastStale = stale
                device.waitForIdle()
            }
        }
        throw lastStale ?: error("The scroller went stale $GESTURE_ATTEMPTS times")
    }

    private fun positionOf(scroller: UiObject2, kind: ScrollerKind): Position {
        val viewport = scroller.visibleBounds.toBounds()
        val nodes = scroller.findObjects(By.text(ANY_TEXT)) + scroller.findObjects(By.desc(ANY_TEXT))
        val labels = nodes.mapNotNull { node ->
            runCatching { Label(node.text ?: node.contentDescription, node.visibleBounds.toBounds()) }.getOrNull()
        }
        return positionOf(viewport, kind, labels)
    }
}

private fun Rect.toBounds(): Bounds = Bounds(left, top, right, bottom)

private fun StrokeDirection.toDirection(): Direction = when (this) {
    StrokeDirection.UP -> Direction.UP
    StrokeDirection.DOWN -> Direction.DOWN
    StrokeDirection.LEFT -> Direction.LEFT
    StrokeDirection.RIGHT -> Direction.RIGHT
}

/**
 * How a screen's scroller of a [ScrollerKind] is found. The default picks by shape, which cannot
 * tell a full-screen horizontal pager (taller than wide) from a list: an app with one supplies a
 * finder that selects it by resource id or description.
 */
fun interface ScrollerFinder {
    fun find(device: UiDevice, kind: ScrollerKind): UiObject2

    companion object {
        val Default = ScrollerFinder { device, kind ->
            when (kind) {
                ScrollerKind.VERTICAL -> verticalScroller(device)
                ScrollerKind.HORIZONTAL -> horizontalScroller(device)
            }
        }
    }
}

/**
 * The screen's outer vertical scrollable. A screen can nest a horizontal row inside a vertical
 * list, so `By.scrollable` matches several nodes; pick the largest upright one.
 */
fun verticalScroller(device: UiDevice): UiObject2 =
    scrollers(device).filter { (_, bounds) -> bounds.height() > bounds.width() }
        .maxByOrNull { (_, bounds) -> bounds.height() * bounds.width() }
        ?.first
        ?: error("No vertical scrollable container")

/** The largest landscape scrollable: a nested image row or a pager, not the vertical list. */
fun horizontalScroller(device: UiDevice): UiObject2 =
    scrollers(device).filter { (_, bounds) -> bounds.width() > bounds.height() }
        .maxByOrNull { (_, bounds) -> bounds.width() * bounds.height() }
        ?.first
        ?: error("No horizontal scrollable row")

/** Every scrollable node with its bounds; a node that goes stale mid-lookup is skipped. */
private fun scrollers(device: UiDevice): List<Pair<UiObject2, Rect>> =
    device.findObjects(By.scrollable(true))
        .mapNotNull { node -> runCatching { node.visibleBounds }.getOrNull()?.let { node to it } }
