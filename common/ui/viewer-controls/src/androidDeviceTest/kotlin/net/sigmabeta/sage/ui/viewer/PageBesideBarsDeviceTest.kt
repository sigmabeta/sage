package net.sigmabeta.sage.ui.viewer

import android.content.Intent
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import net.sigmabeta.sage.ui.navscaffold.NAV_BAR_TAG
import net.sigmabeta.sage.ui.navscaffold.NAV_RAIL_TAG
import org.junit.After
import org.junit.Before
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Page and all bars in each frame of a real window: the Page has what the shell's and the system's leave. */
class PageBesideBarsDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: ViewerShellActivity
    private val frames = mutableListOf<Frame>()
    private var systemBars = 1f
    private var statusBarHeight = 0

    /**
     * [area] is where the Pages may be and [free] what all bars leave free of the window. [app] and [system] are
     * how much shows, from 0 to 1, of the shell's bottom bar or rail and of the system's bars.
     */
    private data class Frame(
        val millis: Long,
        val page: Rect?,
        val area: Rect?,
        val free: Rect,
        val app: Float,
        val system: Float,
    ) {
        val isBesideBars: Boolean get() = area != null && area.isNear(free)

        /** Whole Pages, in the middle of their area up and down. */
        val isPageInArea: Boolean
            get() = page != null && area != null && page.height <= area.height + NEAR_PX &&
                abs(page.center.y - area.center.y) <= NEAR_PX
    }

    @Before
    fun openApp() {
        val intent = Intent(instrumentation.targetContext, ViewerShellActivity::class.java)
        activity = instrumentation.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            as ViewerShellActivity
        instrumentation.waitForIdleSync()
        onMain {
            statusBarHeight = checkNotNull(ViewCompat.getRootWindowInsets(window.decorView))
                .getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars()).top
            ViewCompat.setWindowInsetsAnimationCallback(window.decorView, SystemBarsProgress())
        }
    }

    @After
    fun close() = onMain { finish() }

    @Test
    fun thePageFollowsAllBarsAsTheyMoveAsOne() {
        onMain { openViewer("viewer") }
        awaitOnMain("the viewer never finished opening") { look(millis = 0).isBesideBars }

        val hiding = record(until = 0f)
        check(hiding, "hiding")
        val window = onMainGet { Rect(Offset.Zero, IntSize(window.decorView.width, window.decorView.height).toSize()) }
        assertEquals(window, hiding.last().area, "with no bars the Page has the whole window")

        val showing = record(until = 1f) { tapPage() }
        check(showing, "showing")
        val before = checkNotNull(hiding.first().page)
        val after = checkNotNull(showing.last().page)
        assertTrue(after.isNear(before), "the Page was at $before and came back at $after")
    }

    private fun check(frames: List<Frame>, what: String) {
        val behind = frames.filterNot { it.isBesideBars }
        assertEquals(emptyList(), behind, "$what: the Page's area is not what the bars leave free")
        val off = frames.filterNot { it.isPageInArea }
        assertEquals(emptyList(), off, "$what: the Page is not whole and centred in its area")
        assertTrue(frames.any { it.app in MIDWAY }, "$what: the shell's bars jumped")
        val apart = frames.halfway { it.app } - frames.halfway { it.system }
        assertTrue(abs(apart) < MAX_APART_MS, "$what: the shell's bars are $apart ms from the system's: $frames")
    }

    /** When the bars that [shown] gives are first on the other side of half shown. */
    private fun List<Frame>.halfway(shown: (Frame) -> Float): Long {
        val before = shown(first()) > HALF
        return first { shown(it) > HALF != before }.millis
    }

    /** What each frame shows from [start] until all bars have come to rest at [until]. */
    private fun record(until: Float, start: () -> Unit = {}): List<Frame> {
        var isRecording = true
        var atRest = 0
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!isRecording) return
                val frame = look(frameTimeNanos / NANOS_PER_MS)
                frames += frame
                atRest = if (frame.app == until && frame.system == until) atRest + 1 else 0
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
        onMain {
            frames.clear()
            Choreographer.getInstance().postFrameCallback(callback)
        }
        start()
        awaitOnMain("the bars never came to rest at $until") { atRest >= FRAMES_AT_REST }
        onMain { isRecording = false }
        return frames.toList()
    }

    private fun awaitOnMain(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        var isMet = false
        while (!isMet && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(POLL_MS)
            onMain { isMet = condition() }
        }
        assertTrue(isMet, message)
    }

    private fun look(millis: Long): Frame {
        val nodes = activity.window.decorView.composeRoots()
            .flatMap { it.semanticsOwner.unmergedRootSemanticsNode.withDescendants() }
            .toList()
        val page = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("page 1") }
        val bar = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == NAV_BAR_TAG }
        val rail = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == NAV_RAIL_TAG }
        val topBar = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == TOP_BAR }
        val strip = nodes.firstOrNull { SemanticsProperties.HorizontalScrollAxisRange in it.config }
        val height = activity.window.decorView.height
        return Frame(
            millis = millis,
            page = page?.place(),
            area = strip?.place(),
            free = freeOf(topBar?.place(), rail?.place(), bar?.place()),
            // Composed but not laid out yet, a bar has no size.
            app = when {
                bar != null && bar.size.height > 0 -> (height - bar.positionInRoot.y) / bar.size.height
                rail != null && rail.size.width > 0 -> rail.positionInRoot.x / rail.size.width + 1f
                else -> 0f
            },
            system = systemBars,
        )
    }

    private fun SemanticsNode.place() = Rect(positionInRoot, size.toSize())

    /** What the shell's bars at these places and the system's leave free of the window. */
    private fun freeOf(topBar: Rect?, rail: Rect?, bottomBar: Rect?): Rect {
        val decor = activity.window.decorView
        val density = Density(activity)
        val system = activity.systemBars
        val bottom = (decor.height - system.getBottom(density)).toFloat()
        return Rect(
            left = maxOf(rail?.right ?: 0f, system.getLeft(density, LayoutDirection.Ltr).toFloat()),
            top = maxOf(topBar?.bottom ?: 0f, system.getTop(density).toFloat()),
            right = (decor.width - system.getRight(density, LayoutDirection.Ltr)).toFloat(),
            bottom = minOf(bottomBar?.takeIf { it.height > 0f }?.top ?: bottom, bottom),
        )
    }

    /** Follows the status bar. The window's own insets are at their end from the first frame. */
    private inner class SystemBarsProgress : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
        override fun onProgress(
            insets: WindowInsetsCompat,
            runningAnimations: List<WindowInsetsAnimationCompat>,
        ): WindowInsetsCompat {
            systemBars = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top.toFloat() / statusBarHeight
            return insets
        }
    }

    private fun tapPage() {
        val decor = activity.window.decorView
        instrumentation.uiAutomation.executeShellCommand("input tap ${decor.width / 2} ${decor.height / 2}").close()
    }

    private fun View.composeRoots(): Sequence<RootForTest> = sequence {
        if (this@composeRoots is RootForTest) yield(this@composeRoots)
        if (this@composeRoots is ViewGroup) {
            for (i in 0 until childCount) yieldAll(getChildAt(i).composeRoots())
        }
    }

    private fun SemanticsNode.withDescendants(): Sequence<SemanticsNode> =
        sequenceOf(this) + children.asSequence().flatMap { it.withDescendants() }

    private fun <T> onMainGet(block: ViewerShellActivity.() -> T): T {
        var result: T? = null
        onMain { result = block() }
        return checkNotNull(result)
    }

    private fun onMain(block: ViewerShellActivity.() -> Unit) = instrumentation.runOnMainSync { activity.block() }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 20L

        /** Long enough for the strip to settle at its new size too. */
        const val FRAMES_AT_REST = 20
        const val TOP_BAR = "sage-tab-shell-top-bar"

        /** The bars and the Page are each rounded to whole pixels. */
        const val NEAR_PX = 2f

        fun Rect.isNear(other: Rect): Boolean = abs(left - other.left) <= NEAR_PX && abs(top - other.top) <= NEAR_PX &&
            abs(right - other.right) <= NEAR_PX && abs(bottom - other.bottom) <= NEAR_PX

        val MIDWAY = 0.1f..0.9f
        const val HALF = 0.5f

        /** The shell's bars start some frames later, as they are composed first. */
        const val MAX_APART_MS = 150L
        const val NANOS_PER_MS = 1_000_000L
    }
}
