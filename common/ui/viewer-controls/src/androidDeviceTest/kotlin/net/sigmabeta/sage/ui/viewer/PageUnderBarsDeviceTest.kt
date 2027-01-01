package net.sigmabeta.sage.ui.viewer

import android.content.Intent
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.toSize
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import net.sigmabeta.sage.ui.navscaffold.NAV_BAR_TAG
import org.junit.After
import org.junit.Before
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Page and the shell's bars in each frame of a real window, while the system's bars come and go too. */
class PageUnderBarsDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: ViewerShellActivity
    private val frames = mutableListOf<Frame>()
    private var systemBars = 1f
    private var statusBarHeight = 0

    /** [app] and [system] are how much of the shell's bottom bar and of the system's bars shows, from 0 to 1. */
    private data class Frame(val millis: Long, val page: Rect?, val app: Float, val system: Float)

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
    fun thePageStaysPutAndAllBarsMoveAsOne() {
        onMain { openViewer("viewer") }
        SystemClock.sleep(OPENED_MS)

        val hiding = record()
        assertEquals(0f, hiding.last().app, "the bars should have hidden")
        check(hiding, "hiding")

        val showing = record { tapPage() }
        assertTrue(showing.any { it.app == 1f }, "the bars should have come back")
        check(showing, "showing")
        assertEquals(hiding.first().page, showing.last().page)
    }

    private fun check(frames: List<Frame>, what: String) {
        assertEquals(1, frames.map { it.page }.distinct().size, "$what: the Page moved: ${frames.map { it.page }}")
        assertTrue(frames.any { it.app in MIDWAY }, "$what: the shell's bars jumped")
        val apart = frames.halfway { it.app } - frames.halfway { it.system }
        assertTrue(abs(apart) < MAX_APART_MS, "$what: the shell's bars are $apart ms from the system's: $frames")
    }

    /** When the bars that [shown] gives are first on the other side of half shown. */
    private fun List<Frame>.halfway(shown: (Frame) -> Float): Long {
        val before = shown(first()) > HALF
        return first { shown(it) > HALF != before }.millis
    }

    /** What each frame shows for [RECORD_MS] after [start]. */
    private fun record(start: () -> Unit = {}): List<Frame> {
        var isRecording = true
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!isRecording) return
                frames += look(frameTimeNanos / NANOS_PER_MS)
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
        onMain {
            frames.clear()
            Choreographer.getInstance().postFrameCallback(callback)
        }
        start()
        SystemClock.sleep(RECORD_MS)
        onMain { isRecording = false }
        return frames.toList()
    }

    private fun look(millis: Long): Frame {
        val nodes = activity.window.decorView.composeRoots()
            .flatMap { it.semanticsOwner.unmergedRootSemanticsNode.withDescendants() }
            .toList()
        val page = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("page 1") }
        val bar = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == NAV_BAR_TAG }
        val height = activity.window.decorView.height
        return Frame(
            millis = millis,
            page = page?.run { Rect(positionInRoot, size.toSize()) },
            // Composed but not laid out yet, it has no height.
            app = bar?.takeIf { it.size.height > 0 }?.run { (height - positionInRoot.y) / size.height } ?: 0f,
            system = systemBars,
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

    private fun onMain(block: ViewerShellActivity.() -> Unit) = instrumentation.runOnMainSync { activity.block() }

    private companion object {
        /** Past the slide that opens the viewer, and before its bars hide. */
        const val OPENED_MS = 900L

        /** Until the bars are at rest, and not yet hiding again after a tap. */
        const val RECORD_MS = 1_400L
        val MIDWAY = 0.1f..0.9f
        const val HALF = 0.5f

        /** The shell's bars start some frames later, as they are composed first. */
        const val MAX_APART_MS = 150L
        const val NANOS_PER_MS = 1_000_000L
    }
}
