package net.sigmabeta.sage.perfbench.device

import android.graphics.Rect
import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import java.util.regex.Pattern

private const val SCROLL_DP_PER_SECOND = 1_200f
private const val LOOKUP_ATTEMPTS = 3
private const val GESTURE_MARGIN_DIVISOR = 10

/**
 * How long a stroke waits after the lift, so a pager finishes its snap and a list its overscroll
 * release before the next stroke or position check. On two phones the frames that followed a lift
 * without a 100 ms break ended within 363 ms. On a Fire tablet a list drew for up to 631 ms, longer
 * than this wait: its position had stopped changing, and the next touch came later still only because
 * finding the scroller takes time. A fixed time rather than a check of the screen: reading the
 * accessibility tree runs on the app's main thread, and would add work to the measured window.
 */
private const val STROKE_SETTLE_MS = 500L

private val ANY_TEXT: Pattern = Pattern.compile(".+")

/**
 * Settled, no-fling scroll gestures and position checks, bound to one [MacrobenchmarkScope].
 *
 * Each stroke is a constant-speed drag that holds still before lifting, so the release has no velocity
 * and the list does not fling. `device.drag` moves in a few steps and lifts at full speed, so the list
 * flings and the next drag catches it at a random offset (frame counts for one commit varied by up to
 * 45% between nightlies). A fling is no better: it waits for accessibility scroll events, so at the end
 * of a screen it times out without moving the list.
 *
 * The drag is the one `UiObject2.scroll` makes (see [dragTouches]), sent by this library because
 * `scroll` then waits up to 1 s for an accessibility scroll event, which never came on a measured
 * phone: every stroke paid the full second. A fixed [STROKE_SETTLE_MS] takes that wait's place.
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

    private val injector = TouchInjector()

    /** Whether an unreadable system window list has already been logged: once per run is enough. */
    private var windowReadFailed = false

    /** One no-fling [stroke] on a freshly resolved [scroller], then a fixed wait and [UiDevice.waitForIdle]. */
    fun stroke(scroller: ScrollerKind, stroke: Stroke) {
        // Only the lookup is retried on a stale node: once touches are sent nothing repeats the stroke.
        val bounds = withScroller(scroller) { it.visibleBounds.toBounds() }
        val area = bounds.gestureArea(margin = device.displayWidth / GESTURE_MARGIN_DIVISOR)
        injector.drag(dragTouches(area, stroke, speed, injector.stepMs))
        SystemClock.sleep(STROKE_SETTLE_MS)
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
     * Fails unless [scroller] returned to [start]: the same texts at the same offsets, or every one
     * of them moved by the same offset of at most [RETURN_SHIFT_TOLERANCE_PX] px (see [returnShift]),
     * which a rounded fractional offset costs without changing the workload. A read that disagrees
     * is retaken once the scroller has settled, so a list still settling from the last stroke is not
     * mistaken for one that drifted. Keeps the screen the check disagreed with, like a missed landing
     * does. An empty [start] has nothing to compare: logged, not failed.
     */
    fun checkReturned(scroller: ScrollerKind, what: String, start: Position, whenChecked: String) {
        if (start.isEmpty()) {
            logInfo("$BENCH_LABEL position $what showed no whole label at the start, nothing to compare $whenChecked")
            return
        }
        var now = position(scroller)
        var shift = returnShift(start, now)
        if (shift == null) {
            now = settledPosition(scroller, what)
            shift = returnShift(start, now)
        }
        if (shift == null) keepFailureArtifacts(device, "position")
        checkReturned(what, start, now, whenChecked)
        if (shift != null && (shift.first != 0 || shift.second != 0)) {
            logInfo("$BENCH_LABEL position $what returned shifted by ${shift.first},${shift.second} px $whenChecked")
        }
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
        logSystemUi(what)
        val start = settledPosition(scroller, what)
        val strokes = outAndBack(direction, pages, outPercent, returnPercent)
        repeat(cycles) { cycle ->
            strokes.forEach { stroke(scroller, it) }
            checkReturned(scroller, what, start, "after cycle ${cycle + 1} of $cycles")
        }
    }

    /**
     * Brings the node [target] selects into view in [scroller], only if it is not already shown whole:
     * strokes toward the end until it is, then returns a [Reveal] whose [Reveal.undo] strokes back only
     * if this moved. A screen tall enough to show the target, or one whose content fits so it has no
     * scroller, is left alone. [what] names the target in logs and failures.
     */
    fun reveal(
        target: BySelector,
        what: String,
        scroller: ScrollerKind = ScrollerKind.VERTICAL,
        percent: Float = DEFAULT_OUT_PERCENT,
        returnPercent: Float = DEFAULT_RETURN_PERCENT,
    ): Reveal = revealWith(scroller, what, percent, returnPercent) { device.findObject(target) }

    /**
     * [reveal] for a nested scroller of kind [target], found by this screen's [ScrollerFinder]: the row
     * a following [cycle] on [target] drives, when nothing else selects it.
     */
    fun reveal(
        target: ScrollerKind,
        what: String,
        scroller: ScrollerKind = ScrollerKind.VERTICAL,
        percent: Float = DEFAULT_OUT_PERCENT,
        returnPercent: Float = DEFAULT_RETURN_PERCENT,
    ): Reveal {
        require(target != scroller) { "A scroller cannot reveal itself" }
        return revealWith(scroller, what, percent, returnPercent) {
            runCatching { finder.find(device, target) }.getOrNull()
        }
    }

    private fun revealWith(
        scroller: ScrollerKind,
        what: String,
        percent: Float,
        returnPercent: Float,
        findTarget: () -> UiObject2?,
    ): Reveal {
        logSystemUi(what)
        return reveal(DeviceRevealDriver(scroller, what, findTarget), scroller, what, percent, returnPercent)
    }

    private fun hasScroller(kind: ScrollerKind): Boolean = runCatching { finder.find(device, kind) }.isSuccess

    /** [RevealDriver] over this screen: each look waits for the scroller to hold still first. */
    private inner class DeviceRevealDriver(
        private val scroller: ScrollerKind,
        private val what: String,
        private val findTarget: () -> UiObject2?,
    ) : RevealDriver {
        override fun look(): RevealView {
            if (!hasScroller(scroller)) return RevealView(viewport = null, target = targetBounds())
            settledPosition(scroller, what)
            return withScroller(scroller) { RevealView(it.visibleBounds.toBounds(), targetBounds()) }
        }

        override fun hasScroller(): Boolean = hasScroller(scroller)

        override fun stroke(stroke: Stroke) = this@Gestures.stroke(scroller, stroke)

        override fun settledPosition(): Position = settledPosition(scroller, what)

        override fun checkReturned(start: Position) = checkReturned(scroller, what, start, "after the reveal's return")

        override fun log(message: String) = logInfo(message)

        private fun targetBounds(): Bounds? = runCatching { findTarget()?.visibleBounds?.toBounds() }.getOrNull()
    }

    /**
     * Runs [read] on a freshly resolved scroller, retrying if the node detached between lookup and
     * read. A lazy list recomposes as it settles, so a node found a moment earlier can go stale
     * before its bounds are read. [read] may run more than once, so it must not move anything.
     */
    private fun <T> withScroller(kind: ScrollerKind, read: (UiObject2) -> T): T {
        var lastStale: StaleObjectException? = null
        repeat(LOOKUP_ATTEMPTS) {
            try {
                return read(finder.find(device, kind))
            } catch (stale: StaleObjectException) {
                lastStale = stale
                device.waitForIdle()
            }
        }
        throw lastStale ?: error("The scroller went stale $LOOKUP_ATTEMPTS times")
    }

    private fun positionOf(scroller: UiObject2, kind: ScrollerKind): Position {
        val viewport = scroller.visibleBounds.toBounds()
        val nodes = scroller.findObjects(By.text(ANY_TEXT)) + scroller.findObjects(By.desc(ANY_TEXT))
        val labels = nodes.mapNotNull { node ->
            runCatching { Label(node.text ?: node.contentDescription, node.visibleBounds.toBounds()) }.getOrNull()
        }
        return positionOf(viewport, kind, labels, coveredRegions())
    }

    /**
     * The screen regions system UI covers, or none when the window list cannot be read: a position
     * check that loses the covered regions still compares whole labels, as it always did, and the
     * degradation is logged once.
     */
    private fun coveredRegions(): List<Bounds> = runCatching { systemUiCovered() }.getOrElse { failure ->
        if (!windowReadFailed) {
            windowReadFailed = true
            logInfo("$BENCH_LABEL position checks cannot read the system window list, using none: $failure")
        }
        emptyList()
    }

    /** Logs the regions every position of [what] leaves out, once per cycle or reveal rather than per poll. */
    private fun logSystemUi(what: String) {
        val covered = coveredRegions().joinToString(", ") { "[${it.left},${it.top}]-[${it.right},${it.bottom}]" }
        logInfo("$BENCH_LABEL position $what covered by system UI: ${covered.ifEmpty { "none" }}")
    }
}

/** The bounds a UiAutomator [Rect] describes, as the position code reads them. */
internal fun Rect.toBounds(): Bounds = Bounds(left, top, right, bottom)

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
