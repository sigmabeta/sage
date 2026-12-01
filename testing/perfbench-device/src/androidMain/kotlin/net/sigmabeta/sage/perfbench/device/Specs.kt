package net.sigmabeta.sage.perfbench.device

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice

private const val DEFAULT_TIMEOUT_MS = 10_000L
private const val DEFAULT_SCROLL_CYCLES = 3
private const val DEFAULT_WARM_UP_CYCLES = 1

/**
 * The signal that a screen's content has landed, waited for before anything is measured.
 *
 * @property landing a selector for content that proves the screen's own modules emitted, not just
 *   that a shell composed.
 * @property landingGone content that must have disappeared: a menu row can carry the same text as
 *   its destination's title, so a link that only switched tabs would otherwise look like a landing.
 * @property needsScrollable also wait for a scrollable node.
 * @property until an extra wait-until condition, true when the screen is ready.
 */
class Ready(
    val landing: BySelector,
    val landingGone: BySelector? = null,
    val needsScrollable: Boolean = true,
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    val until: ((UiDevice) -> Boolean)? = null,
)

/**
 * An unmeasured step that runs once per Scenario, after the compilation reset (which reinstalls the
 * app and so discards anything stored before it), then waits for [ready]. Use it for state that
 * must not land inside a measured iteration, such as a first-run sign-in.
 */
class Seed(
    val ready: Ready? = null,
    val action: (MacrobenchmarkScope) -> Unit,
)

/**
 * One scroll Scenario of the `ui` axis.
 *
 * Setup for every iteration is, in order: wake and lock portrait, home, [beforeEach], the launch at
 * [start], the [ready] wait, the settle wait, then [warmUpCycles] unmeasured cycles of [gesture] so
 * every measured iteration starts from the same cache state. The first iteration also runs [seed].
 * Then [gesture] runs [scrollCycles] times inside the measured block.
 *
 * @property id the Scenario id written to the result and matched by the `scenario` argument.
 * @property testName names the Perfetto trace and failure artifacts.
 * @property traceSections names of trace sections whose summed time is recorded next to frame timing.
 * @property beforeEach an unmeasured reset run before every iteration's launch.
 * @property settleOn the scroller whose position must hold still before the warm-up, or null to skip.
 * @property scrollerFinder how the scrollers are found; override for a full-screen horizontal pager.
 * @property gesture the measured workload: given the number of cycles, drive [Gestures]. It should
 *   end where it started (use [Gestures.checkReturned] or [Gestures.cycle]).
 */
class UiSpec(
    val id: String,
    val testName: String,
    val start: StartPoint,
    val ready: Ready,
    val gesture: Gestures.(cycles: Int) -> Unit,
    val traceSections: List<String> = emptyList(),
    val seed: Seed? = null,
    val beforeEach: ((MacrobenchmarkScope) -> Unit)? = null,
    val settleOn: ScrollerKind? = ScrollerKind.VERTICAL,
    val scrollCycles: Int = DEFAULT_SCROLL_CYCLES,
    val warmUpCycles: Int = DEFAULT_WARM_UP_CYCLES,
    val scrollerFinder: ScrollerFinder = ScrollerFinder.Default,
)

/** The launch a startup Scenario measures. */
enum class StartupKind { COLD, WARM }

/**
 * One startup Scenario of the `startup` axis: time from the launcher intent to the app reporting
 * itself fully drawn.
 *
 * @property awaitContent content the measured block keeps the trace open for, so the app's
 *   `reportFullyDrawn()` lands inside the measured window even if the first frame is blank.
 * @property seed run once in the first iteration, unmeasured. For a [StartupKind.COLD] Scenario the
 *   process is killed and the page cache dropped afterwards, so the measured launch still starts cold.
 */
class StartupSpec(
    val id: String,
    val testName: String,
    val kind: StartupKind,
    val awaitContent: BySelector,
    val awaitContentTimeoutMs: Long = DEFAULT_TIMEOUT_MS,
    val seed: Seed? = null,
    val beforeEach: ((MacrobenchmarkScope) -> Unit)? = null,
)
