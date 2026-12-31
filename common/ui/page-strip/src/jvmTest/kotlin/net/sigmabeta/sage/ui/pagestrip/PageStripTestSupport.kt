@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Helpers shared by the page strip's desktop UI tests. */

internal class Strip(val decoder: FlatColourDecoder) {
    lateinit var state: PageStripState
    lateinit var scope: CoroutineScope
    val focusChanges = mutableStateListOf<Int>()
    var taps = 0
}

internal fun ComposeUiTest.showStrip(
    initialPage: Int,
    decoder: FlatColourDecoder = FlatColourDecoder(),
    width: Dp = 400.dp,
    height: Dp = 300.dp,
    snapToPages: Boolean = true,
): Strip {
    val strip = Strip(decoder)
    setTestContent {
        strip.state = rememberPageStripState(initialPage, onFocusedPageChange = { strip.focusChanges += it })
        strip.scope = rememberCoroutineScope()
        Box(Modifier.viewport(width, height)) {
            PageStrip(
                state = strip.state,
                decoder = strip.decoder,
                onTap = { strip.taps++ },
                modifier = Modifier.fillMaxSize(),
                snapToPages = snapToPages,
            )
        }
    }
    waitForIdle()
    return strip
}

/**
 * The density the strip is shown at, in pixels per dp, when a desktop run sets
 * [TEST_DENSITY_VARIABLE] to show it at a phone's density; null to use the host's own. The desktop
 * host runs at 1, a phone at 2 to 4.
 */
internal val testDensity: Float? = System.getenv(TEST_DENSITY_VARIABLE)?.toFloatOrNull()

/**
 * The strip's density, in pixels per dp: [testDensity] when set, else the host's. Gestures are
 * sized with it (see [px]), and the strip's dp bounds are converted to its pixels with it.
 */
internal val ComposeUiTest.stripDensity: Float get() = testDensity ?: density.density

/**
 * [distance] in the strip's pixels. Gestures are sized in dp, so that a drag covers the same part
 * of a Page, and is as fast relative to the fling threshold, at any density.
 */
internal fun ComposeUiTest.px(distance: Dp): Float = distance.value * stripDensity

/**
 * Set to run the desktop specs at a phone's density, for example `PAGE_STRIP_TEST_DENSITY=2.625`.
 * It isn't a task input, so run `jvmTest` with `--rerun` when changing it.
 */
internal const val TEST_DENSITY_VARIABLE = "PAGE_STRIP_TEST_DENSITY"

/**
 * Sets [content], shown at [testDensity] when it is set. Touch slop scales with it, as a phone's
 * does; the test's own [ComposeUiTest.density] and the bounds it reports stay the host's.
 */
internal fun ComposeUiTest.setTestContent(content: @Composable () -> Unit) {
    setContent {
        val scale = testDensity
        if (scale == null) {
            content()
        } else {
            val host = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(scale, host.fontScale),
                LocalViewConfiguration provides
                    ScaledViewConfiguration(LocalViewConfiguration.current, scale / host.density),
                content = content,
            )
        }
    }
}

/** [base], with its touch slop (in pixels) scaled by [scale]; times and sizes in dp are the same. */
private class ScaledViewConfiguration(
    private val base: ViewConfiguration,
    private val scale: Float,
) : ViewConfiguration by base {
    override val touchSlop: Float get() = base.touchSlop * scale
}

/**
 * The strip's viewport, [width] by [height], from the window's top-left. It keeps that size even
 * when it overflows the window, as it does on the desktop host at a phone's [testDensity].
 */
internal fun Modifier.viewport(width: Dp, height: Dp) =
    wrapContentSize(Alignment.TopStart, unbounded = true).size(width, height).testTag(VIEWPORT)

/** What is drawn at the viewport's centre. */
internal fun ComposeUiTest.colourAtCentre(): Color {
    val pixels = onNodeWithTag(VIEWPORT).captureToImage().toPixelMap()
    return pixels[pixels.width / 2, pixels.height / 2]
}

internal fun ComposeUiTest.isFullyVisible(page: Int): Boolean {
    val viewport = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()
    val bounds = onNodeWithContentDescription("page ${page + 1}").getUnclippedBoundsInRoot()
    return bounds.within(viewport)
}

internal fun DpRect.within(outer: DpRect): Boolean {
    val slack = 1.dp
    return left >= outer.left - slack && right <= outer.right + slack &&
        top >= outer.top - slack && bottom <= outer.bottom + slack
}

internal fun ComposeUiTest.press(key: Key) {
    onNodeWithTag(VIEWPORT).performKeyInput { pressKey(key) }
    mainClock.advanceTimeBy(TURN_SETTLE_MS)
    waitForIdle()
}

internal fun ComposeUiTest.zoomIn(strip: Strip, factor: Float) {
    strip.scope.launch { strip.state.zoomableState.zoomTo(factor, animationSpec = SnapSpec()) }
    waitForIdle()
}

internal fun ComposeUiTest.scroller() =
    onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))

/** How far [page]'s centre is from the viewport's centre, horizontally. */
internal fun ComposeUiTest.distanceFromCentre(page: Int): Dp {
    val viewport = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()
    val bounds = onNodeWithContentDescription("page ${page + 1}").getUnclippedBoundsInRoot()
    return abs(((bounds.left + bounds.right) - (viewport.left + viewport.right)).value / 2).dp
}

/** Five portrait Pages in a portrait viewport, one Page wide: paging applies unless turned off. */
internal fun ComposeUiTest.showNarrowStrip(initialPage: Int, snapToPages: Boolean = true) =
    showStrip(initialPage, width = 300.dp, height = 500.dp, snapToPages = snapToPages)

/** Drags from [startX] to [endX] (relative to the viewport's centre) over [durationMillis], then settles. */
internal fun ComposeUiTest.drag(startX: Dp, endX: Dp, durationMillis: Long) {
    val from = px(startX)
    val to = px(endX)
    onNodeWithTag(VIEWPORT).performTouchInput {
        swipe(Offset(centerX + from, centerY), Offset(centerX + to, centerY), durationMillis)
    }
    mainClock.advanceTimeBy(TAP_SETTLE_MS)
    waitForIdle()
}

/** The strip's offset as announced to accessibility, in pixels. */
internal fun ComposeUiTest.announcedOffset(): Float =
    scroller().fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()

/** True when the strip sits on a Page boundary, as paging leaves it in a narrow viewport. */
internal fun ComposeUiTest.isOnAPage(): Boolean {
    val pageWidth = onNodeWithContentDescription("page 1").fetchSemanticsNode().size.width
    val offset = announcedOffset()
    return abs(offset - (offset / pageWidth).roundToInt() * pageWidth) < 1f
}

/** A strip whose size the test changes; [show] puts five Pages on screen. */
internal class SizedStrip(width: Dp, height: Dp) {
    val strip = Strip(FlatColourDecoder())
    var width by mutableStateOf(width)
    var height by mutableStateOf(height)
    var shown by mutableStateOf(true)
}

internal fun ComposeUiTest.show(sized: SizedStrip, initialPage: Int, snapToPages: Boolean = true) {
    val strip = sized.strip
    setTestContent {
        strip.state = rememberPageStripState(initialPage, onFocusedPageChange = { strip.focusChanges += it })
        strip.scope = rememberCoroutineScope()
        Box(Modifier.viewport(sized.width, sized.height)) {
            if (sized.shown) {
                PageStrip(
                    strip.state,
                    strip.decoder,
                    onTap = { strip.taps++ },
                    modifier = Modifier.fillMaxSize(),
                    snapToPages = snapToPages,
                )
            }
        }
    }
    waitForIdle()
}

/**
 * Page [page] spans the viewport's centre. A node's bounds keep its unscaled width under the
 * zoom, so the zoomed width is the distance between two Pages' left edges.
 */
internal fun ComposeUiTest.isUnderCentre(page: Int): Boolean {
    val viewport = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()
    fun left(index: Int) = onNodeWithContentDescription("page ${index + 1}").getUnclippedBoundsInRoot().left
    val zoomedWidth = left(1) - left(0)
    val centreX = (viewport.left + viewport.right) / 2
    return left(page) <= centreX && centreX <= left(page) + zoomedWidth
}

/** Well inside a Turn's animation. */
internal const val QUICK_REPEAT_MS = 100L

internal const val HALF_TURN_MS = 125L

/** A drag slow enough not to count as a fling. */
internal const val SLOW_DRAG_MS = 1000L

/** Between the moves of a drag too slow to count as a fling. */
internal const val SLOW_MOVE_MS = 250L

/** A drag fast enough to count as a fling whatever its distance. */
internal const val FLING_MS = 30L

/** Soon after a swipe's release: well inside its settle. */
internal const val DOUBLE_TAP_AFTER_SWIPE_MS = 50L

/** Soon after a tap: inside the double-tap timeout. */
internal const val SOON_AFTER_TAP_MS = 100L

/** A clearly horizontal swipe, quick but not a long way. */
internal const val QUICK_SWIPE_MS = 200L

internal const val ZOOM_TOLERANCE = 0.05f

/** Frames to watch a caught settle for, longer than a Turn's animation. */
internal const val SETTLE_FRAMES = 20

/** Longer than the wait for a second tap of a double tap. */
internal const val TAP_SETTLE_MS = 1000L

/** Longer than a Turn's animation. */
internal const val TURN_SETTLE_MS = 400L

internal const val VIEWPORT = "viewport"

/** Frames each way of an animated resize. */
internal const val RESIZE_FRAMES = 12

/**
 * How far a frame may sit from the rule during a resize: a Page node's bounds are read in Dp
 * from a layout placed on whole pixels.
 */
internal const val RESIZE_TOLERANCE_PX = 1f

/** Wheel notches per zoom gesture in the tests. */
internal const val WHEEL_NOTCHES = 3
