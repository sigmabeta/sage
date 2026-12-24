package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.Level
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.abs
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
abstract class LevelBarMotionTestBase {
    private val toggle: (String) -> SageAction = { SageAction.Noop }
    protected var model by mutableStateOf(bar("used" to 8.0))
    protected var animationScale by mutableStateOf(1f)
    protected var direction by mutableStateOf(LayoutDirection.Ltr)
    protected var rowShown by mutableStateOf(true)
    protected lateinit var colors: ColorScheme

    /** A bar whose value texts stay the same, so only the drawing changes with the values. */
    protected fun bar(
        vararg levels: Pair<String, Double>,
        hidden: Set<String> = emptySet(),
        end: Double = 32.0,
        endLabel: String = "32 GB",
        id: String = "memory",
        valueText: String = "GB",
    ) = LevelBarListModel(
        levelBarId = id,
        title = "Memory",
        levels = levels.map { (levelId, value) -> Level(levelId, levelId, value, valueText) }.toImmutableList(),
        end = end,
        startLabel = "0 GB",
        endLabel = endLabel,
        hiddenLevelIds = hidden.toImmutableSet(),
        onToggleLevel = toggle,
    )

    @Composable
    protected fun Themed(content: @Composable () -> Unit) {
        MaterialTheme {
            colors = MaterialTheme.colorScheme
            ProvideSageRenderers(MapStringProvider(SageComponentStrings.english) { it.toString() }) {
                CompositionLocalProvider(
                    LocalAnimationScale provides animationScale,
                    LocalLayoutDirection provides direction,
                    content = content,
                )
            }
        }
    }

    @Composable
    protected fun Row(model: LevelBarListModel) {
        Box(Modifier.width(332.dp).background(MaterialTheme.colorScheme.background).testTag(ROW)) {
            LevelBarListItem(model, ActionSink { }, Modifier, PaddingValues(horizontal = 16.dp))
        }
    }

    protected fun ComposeUiTest.render(initial: LevelBarListModel) {
        model = initial
        mainClock.autoAdvance = false
        setContent { Themed { if (rowShown) Row(model) } }
    }

    protected fun ComposeUiTest.change(to: LevelBarListModel, millis: Long = 0) {
        model = to
        mainClock.advanceTimeByFrame()
        if (millis > 0) mainClock.advanceTimeBy(millis)
    }

    protected fun ComposeUiTest.settle() = mainClock.advanceTimeBy(5_000)

    protected fun ComposeUiTest.bounds(tag: String): Rect = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    protected fun ComposeUiTest.row(): PixelMap = onNodeWithTag(ROW).captureToImage().toPixelMap()

    /** The colour at [fraction] of the bar from its start, on its middle line. */
    protected fun ComposeUiTest.barColor(fraction: Double, pixels: PixelMap = row()): Color {
        val bar = bounds(LEVEL_BAR_GRAPHIC_TAG)
        val x = if (direction == LayoutDirection.Rtl) {
            (bar.right - fraction * bar.width).toInt().coerceIn(bar.left.toInt(), bar.right.toInt() - 1)
        } else {
            (bar.left + fraction * bar.width).toInt()
        }
        return pixels[x, (bar.top + 12 * density.density).toInt()]
    }

    /** Where the Level in [color] ends, as a fraction of the bar from its start, or null when absent. */
    protected fun ComposeUiTest.levelEnd(color: Color): Double? {
        val pixels = row()
        val bar = bounds(LEVEL_BAR_GRAPHIC_TAG)
        val y = (bar.top + 12 * density.density).toInt()
        val shown = (bar.left.toInt() until bar.right.toInt()).filter { distance(pixels[it, y], color) < 0.02f }
        if (shown.isEmpty()) return null
        return if (direction == LayoutDirection.Rtl) {
            (bar.right - shown.first()) / bar.width.toDouble()
        } else {
            (shown.last() + 1 - bar.left) / bar.width.toDouble()
        }
    }

    /** Where the primary Level ends, as a fraction of the bar from its start. */
    protected fun ComposeUiTest.primaryEnd(): Double = levelEnd(colors.primary) ?: error("primary Level not drawn")

    protected fun distance(first: Color, second: Color): Float =
        abs(first.red - second.red) + abs(first.green - second.green) + abs(first.blue - second.blue)

    protected fun assertBetween(from: Color, to: Color, actual: Color, what: String) {
        assertTrue(distance(actual, from) > 0.03f, "$what has left $from: $actual")
        assertTrue(distance(actual, to) > 0.03f, "$what has not reached $to: $actual")
    }

    protected fun freshPixels(settled: LevelBarListModel): IntArray {
        var pixels = IntArray(0)
        runComposeUiTest {
            render(settled)
            settle()
            pixels = row().buffer
        }
        return pixels
    }

    /** The colour just above the bar, where only the divider draws, over the end label's centre. */
    protected fun ComposeUiTest.dividerColor(): Color {
        val x = bounds(LEVEL_BAR_END_LABEL_TAG).center.x.toInt()
        val pixels = row()
        val y = (bounds(LEVEL_BAR_GRAPHIC_TAG).top + 2 * density.density).toInt()
        return (x - 1..x + 1).map { pixels[it, y] }.maxBy { distance(it, colors.background) }
    }

    /** The strongest contrast with the background in the first pixels under the bar's start. */
    protected fun ComposeUiTest.startLabelContrast(): Float {
        val bar = bounds(LEVEL_BAR_GRAPHIC_TAG)
        val pixels = row()
        val top = (bar.top + 26 * density.density).toInt()
        return (top until bar.bottom.toInt()).maxOf { y ->
            (0..6).maxOf { x -> distance(pixels[bar.left.toInt() + x, y], colors.background) }
        }
    }

    /** The largest colour change between neighbouring frames at [fraction] while [from] changes to [to]. */
    protected fun largestFrameStep(from: LevelBarListModel, to: LevelBarListModel, fraction: Double): Float {
        var largest = 0f
        runComposeUiTest {
            render(from)
            var previous = barColor(fraction)
            change(to)
            repeat(48) {
                mainClock.advanceTimeByFrame()
                val current = barColor(fraction)
                largest = maxOf(largest, distance(previous, current))
                previous = current
            }
            settle()
            largest = maxOf(largest, distance(previous, barColor(fraction)))
        }
        return largest
    }

    /** The last column of the row with anything drawn on the legend's line. */
    protected fun ComposeUiTest.legendInkEnd(): Int {
        val pixels = row()
        val item = bounds(LEGEND_ITEM)
        return (0 until pixels.width).last { x ->
            // Any ink counts: the edge of a text that is still fading in is faint.
            (item.top.toInt() until item.bottom.toInt()).any { y -> pixels[x, y] != colors.background }
        }
    }
}

internal const val ROW = "row"
internal const val LEGEND_ITEM = LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX + "used"
