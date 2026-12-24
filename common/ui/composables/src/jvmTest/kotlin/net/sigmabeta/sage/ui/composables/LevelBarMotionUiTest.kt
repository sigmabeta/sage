package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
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
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

@OptIn(ExperimentalTestApi::class)
class LevelBarMotionUiTest : LevelBarMotionTestBase() {
    @Test
    fun `the first frame is already settled`() {
        val models = listOf(
            bar("used" to 25.0, "reserved" to 10.0, "budget" to 20.0),
            bar("used" to 25.0, "reserved" to 10.0, "budget" to 20.0, hidden = setOf("reserved")),
            bar("used" to 40.0, "budget" to 20.0),
            bar("used" to 64.0, end = 8.0),
        )
        models.forEach { initial ->
            runComposeUiTest {
                render(initial)
                val first = row().buffer
                settle()
                assertContentEquals(row().buffer, first)
            }
        }
    }

    @Test
    fun `a value change moves the Level's end and settles exactly`() {
        val target = bar("used" to 24.0)
        val expected = freshPixels(target)
        runComposeUiTest {
            render(bar("used" to 8.0))
            assertEquals(0.25, primaryEnd(), 0.01)
            change(target, millis = 80)
            val partway = primaryEnd()
            assertTrue(partway > 0.27 && partway < 0.73, "partway: $partway")
            settle()
            assertEquals(0.75, primaryEnd(), 0.01)
            assertContentEquals(expected, row().buffer)
        }
    }

    @Test
    fun `hiding a Level shrinks it to the start and showing grows it`() = runComposeUiTest {
        render(bar("used" to 16.0))
        assertEquals(0.5, primaryEnd(), 0.01)
        val hideStart = mainClock.currentTime
        change(bar("used" to 16.0, hidden = setOf("used")), millis = 60)
        assertEquals(colors.primary, barColor(0.02), "the start of Used at full opacity")
        val partway = primaryEnd()
        assertTrue(partway > 0.02 && partway < 0.48, "partway: $partway")
        assertEquals(colors.surfaceContainerHighest, barColor(0.48), "the end has moved in")

        var last = partway
        var visibleAfter200 = false
        while (true) {
            mainClock.advanceTimeByFrame()
            val now = levelEnd(colors.primary) ?: 0.0
            assertTrue(now <= last, "the end moves one way only: $last then $now")
            last = now
            val elapsed = mainClock.currentTime - hideStart
            if (elapsed >= 200 && now > 0.0) visibleAfter200 = true
            if (now == 0.0) break
            assertTrue(elapsed < 1_000, "still shrinking after a second: $now")
        }
        assertTrue(visibleAfter200, "still visible after 200 ms")
        settle()
        assertEquals(colors.surfaceContainerHighest, barColor(0.02))

        change(bar("used" to 16.0), millis = 60)
        assertEquals(colors.primary, barColor(0.02), "the start of Used grows at full opacity")
        val growing = primaryEnd()
        assertTrue(growing > 0.0 && growing < 0.48, "growing from the start: $growing")
        assertEquals(colors.surfaceContainerHighest, barColor(0.48), "the end has not arrived")
        var previous = growing
        while (previous < 0.48) {
            mainClock.advanceTimeByFrame()
            val now = primaryEnd()
            assertTrue(now >= previous, "the end grows one way only: $previous then $now")
            previous = now
        }
        settle()
        assertEquals(0.5, primaryEnd(), 0.01)
    }

    @Test
    fun `Excess fades when its cause is hidden`() {
        val before = bar("used" to 28.0, "budget" to 8.0)
        val after = bar("used" to 28.0, "budget" to 8.0, hidden = setOf("budget"))
        val expected = freshPixels(after)
        runComposeUiTest {
            render(before)
            val gap = (30..80).map { it / 100.0 }.first { barColor(it) == colors.surfaceContainerHighest }
            change(after, millis = 60)
            assertBetween(colors.surfaceContainerHighest, colors.primary, barColor(gap), "between the stripes")
            settle()
            assertEquals(colors.primary, barColor(gap))
            assertContentEquals(expected, row().buffer)
        }
    }

    @Test
    fun `the stripe directions crossfade`() {
        val levels = arrayOf("used" to 28.0, "reserved" to 4.0, "budget" to 12.0)
        val after = bar(*levels, hidden = setOf("reserved"))
        val expected = freshPixels(after)
        runComposeUiTest {
            render(bar(*levels))
            change(after, millis = 60)
            val pixels = row()
            val samples = (40..85).map { barColor(it / 100.0, pixels) }
            val blended = samples.count {
                distance(it, colors.primary) > 0.1f && distance(it, colors.surfaceContainerHighest) > 0.1f
            }
            assertTrue(blended > samples.size / 4, "both directions show partly: $blended of ${samples.size}")
            settle()
            assertContentEquals(expected, row().buffer)
        }
    }

    @Test
    fun `the scale extends and returns with the divider and end label`() {
        val inside = bar("used" to 24.0, "budget" to 20.0)
        val past = bar("used" to 40.0, "budget" to 20.0)
        val expectedPast = freshPixels(past)
        val expectedInside = freshPixels(inside)
        runComposeUiTest {
            render(inside)
            val farLabel = bounds(LEVEL_BAR_END_LABEL_TAG).left
            change(past, millis = 100)
            val moving = bounds(LEVEL_BAR_END_LABEL_TAG).left
            settle()
            val settled = bounds(LEVEL_BAR_END_LABEL_TAG).left
            assertTrue(moving < farLabel - 2 && moving > settled + 2, "$farLabel, $moving, $settled")
            assertContentEquals(expectedPast, row().buffer)

            change(inside, millis = 100)
            val returning = bounds(LEVEL_BAR_END_LABEL_TAG).left
            assertTrue(returning > settled + 2 && returning < farLabel - 2, "$settled, $returning, $farLabel")
            settle()
            assertEquals(farLabel, bounds(LEVEL_BAR_END_LABEL_TAG).left)
            assertContentEquals(expectedInside, row().buffer)
        }
    }

    @Test
    fun `the divider fades in as soon as the scale extends`() = runComposeUiTest {
        render(bar("used" to 24.0))
        change(bar("used" to 64.0), millis = 48)
        assertBetween(colors.background, colors.onBackground, dividerColor(), "the divider above the bar")
        settle()
        assertEquals(colors.onBackground, dividerColor())
    }

    @Test
    fun `an extension taken back at once leaves no divider`() {
        val inside = bar("used" to 24.0)
        val expected = freshPixels(inside)
        (0L..3L).forEach { frames ->
            runComposeUiTest {
                render(inside)
                change(bar("used" to 64.0), millis = 16 * frames)
                change(inside)
                settle()
                assertContentEquals(expected, row().buffer, "taken back after $frames frames")
            }
        }
    }

    @Test
    fun `showing a Level past the end moves the scale smoothly`() = runComposeUiTest {
        val levels = arrayOf("used" to 64.0, "budget" to 16.0)
        render(bar(*levels, hidden = setOf("used")))
        val start = bounds(LEVEL_BAR_END_LABEL_TAG).left
        change(bar(*levels), millis = 32)
        val early = bounds(LEVEL_BAR_END_LABEL_TAG).left
        settle()
        val end = bounds(LEVEL_BAR_END_LABEL_TAG).left
        assertTrue(early > (start + end) / 2, "the end label has only begun to move: $start, $early, $end")
    }

    @Test
    fun `the start label fades out on collision and returns`() = runComposeUiTest {
        val inside = bar("used" to 6.0, end = 8.0, endLabel = "8 GB")
        val past = bar("used" to 64.0, end = 8.0, endLabel = "8 GB")
        render(inside)
        val shown = startLabelContrast()
        change(past)
        val seen = (1..30).map {
            mainClock.advanceTimeByFrame()
            startLabelContrast()
        }
        assertTrue(seen.any { it > shown * 0.1f && it < shown * 0.9f }, "partly faded: $shown, $seen")
        settle()
        onNodeWithTag(LEVEL_BAR_START_LABEL_TAG).assertIsNotDisplayed()
        change(inside)
        val returning = (1..60).map {
            mainClock.advanceTimeByFrame()
            startLabelContrast()
        }
        assertTrue(returning.any { it > shown * 0.1f && it < shown * 0.9f }, "partly returned: $shown, $returning")
        settle()
        onNodeWithTag(LEVEL_BAR_START_LABEL_TAG).assertIsDisplayed()
        assertEquals(shown, startLabelContrast())
    }

    @Test
    fun `an interrupted change continues from where it is with its velocity`() = runComposeUiTest {
        render(bar("used" to 8.0))
        change(bar("used" to 24.0), millis = 64)
        val before = primaryEnd()
        // The frame that brings the new model still moves the old way, so measure from after it.
        change(bar("used" to 8.0))
        val turned = primaryEnd()
        assertEquals(before, turned, 0.12, "no jump")
        // The first frame of the new animation only sets its start time; the second one moves.
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(primaryEnd() > turned + 0.01, "carried on by its velocity: $turned, ${primaryEnd()}")
        settle()
        assertEquals(0.25, primaryEnd(), 0.01)
    }

    @Test
    fun `animation scale zero settles within a few frames`() {
        val target = bar("used" to 40.0, "budget" to 20.0, hidden = setOf("budget"))
        val expected = freshPixels(target)
        animationScale = 0f
        runComposeUiTest {
            render(bar("used" to 8.0, "budget" to 20.0))
            change(target)
            repeat(2) { mainClock.advanceTimeByFrame() }
            assertContentEquals(expected, row().buffer)
        }
    }

    @Test
    fun `a larger animation scale takes longer`() {
        val ends = listOf(1f, 4f).map { scale ->
            var end = 0.0
            animationScale = scale
            runComposeUiTest {
                render(bar("used" to 8.0))
                change(bar("used" to 24.0), millis = 100)
                end = primaryEnd()
            }
            end
        }
        assertTrue(ends[1] < ends[0] - 0.05 && ends[1] > 0.25, "scale 1 and 4 after the same time: $ends")
    }

    @Test
    fun `an animation does not recompose`() = runComposeUiTest {
        fun changes() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
        render(bar("used" to 6.0, "budget" to 7.0, end = 8.0))
        val rendered = changes()
        change(bar("used" to 64.0, "budget" to 7.0, end = 8.0, hidden = setOf("budget")), millis = 32)
        val before = changes()
        assertTrue(before > rendered, "the count sees the new model")
        val frames = (1..20).map {
            mainClock.advanceTimeByFrame()
            row().buffer.contentHashCode()
        }
        assertTrue(frames.distinct().size > 8, "the bar is moving: ${frames.distinct().size} distinct frames")
        assertEquals(before, changes(), "compositions during the animation")
    }

    @Test
    fun `a value changed while hidden draws nothing and showing grows to the new value`() = runComposeUiTest {
        render(bar("used" to 4.0, hidden = setOf("used")))
        change(bar("used" to 16.0, hidden = setOf("used")))
        repeat(20) {
            mainClock.advanceTimeByFrame()
            assertEquals(colors.surfaceContainerHighest, barColor(0.02), "hidden draws nothing")
            assertEquals(colors.surfaceContainerHighest, barColor(0.12), "hidden draws nothing")
        }
        change(bar("used" to 16.0), millis = 60)
        assertEquals(colors.primary, barColor(0.02), "the start of Used at full opacity")
        val partway = primaryEnd()
        assertTrue(partway > 0.02 && partway < 0.48, "growing from the start: $partway")
        assertEquals(colors.surfaceContainerHighest, barColor(0.52), "not yet at the new value")
        settle()
        assertEquals(0.5, primaryEnd(), 0.01)
    }

    @Test
    fun `a Level hidden and shown again midway turns around without a jump`() = runComposeUiTest {
        val target = bar("used" to 24.0)
        val expected = freshPixels(target)
        render(bar("used" to 8.0))
        assertEquals(0.25, primaryEnd(), 0.01)
        change(bar("used" to 24.0, hidden = setOf("used")), millis = 64)
        val shrinking = primaryEnd()
        assertTrue(shrinking > 0.05 && shrinking < 0.25, "shrinking toward the start: $shrinking")
        change(bar("used" to 24.0))
        val turned = primaryEnd()
        assertEquals(shrinking, turned, 0.03, "no jump")
        val frames = (1..12).map {
            mainClock.advanceTimeByFrame()
            primaryEnd()
        }
        assertTrue(frames.last() > turned + 0.01, "turned around from $turned: $frames")
        assertTrue(frames.all { it < 0.75 - 0.01 }, "still growing toward its value: $frames")
        settle()
        assertEquals(0.75, primaryEnd(), 0.01)
        assertContentEquals(expected, row().buffer)
    }

    @Test
    fun `hiding a middle Level or the only cause of Excess never jumps between stripes`() {
        val hideMiddle = bar("used" to 28.0, "reserved" to 4.0, "budget" to 12.0)
        val middleHidden = bar("used" to 28.0, "reserved" to 4.0, "budget" to 12.0, hidden = setOf("reserved"))
        val excess = bar("used" to 28.0, "budget" to 8.0)
        val excessHidden = bar("used" to 28.0, "budget" to 8.0, hidden = setOf("budget"))
        var excessGap = 0.0
        runComposeUiTest {
            render(excess)
            excessGap = (30..80).map { it / 100.0 }.first { barColor(it) == colors.surfaceContainerHighest }
        }
        val cases = listOf(
            Triple(hideMiddle, middleHidden, 0.05),
            Triple(hideMiddle, middleHidden, 0.2),
            Triple(excess, excessHidden, 0.05),
            Triple(excess, excessHidden, excessGap),
        )
        val steps = cases.map { (from, to, fraction) -> largestFrameStep(from, to, fraction) }
        val limit = 0.35f * distance(colors.primary, colors.surfaceContainerHighest)
        steps.forEachIndexed { index, step ->
            assertTrue(step < limit, "case $index jumps between neighbouring frames by $step: $steps")
        }
    }

    @Test
    fun `hiding a Level past the end shrinks it and showing never draws past the bar`() {
        val past = bar("used" to 40.0)
        val hidden = bar("used" to 40.0, hidden = setOf("used"))
        val expectedPast = freshPixels(past)
        val expectedHidden = freshPixels(hidden)
        runComposeUiTest {
            render(past)
            val initialLabel = bounds(LEVEL_BAR_END_LABEL_TAG).left
            change(hidden, millis = 60)
            assertEquals(colors.primary, barColor(0.02), "the start of Used at full opacity")
            val shrinking = primaryEnd()
            assertTrue(shrinking > 0.05 && shrinking < 0.95, "shrinking while the scale returns: $shrinking")
            val movingLabel = bounds(LEVEL_BAR_END_LABEL_TAG).left
            assertTrue(movingLabel > initialLabel + 2, "the scale is returning: $initialLabel, $movingLabel")
            settle()
            assertEquals(colors.surfaceContainerHighest, barColor(0.02), "Used has shrunk to nothing")
            assertTrue(levelEnd(colors.primary) == null, "Used is gone")
            val settledLabel = bounds(LEVEL_BAR_END_LABEL_TAG).left
            assertTrue(settledLabel > movingLabel + 2, "the scale has returned: $movingLabel, $settledLabel")
            assertContentEquals(expectedHidden, row().buffer)

            change(past, millis = 60)
            assertEquals(colors.primary, barColor(0.02), "growing from the start at full opacity")
            val growing = primaryEnd()
            assertTrue(growing > 0.02 && growing < 0.95, "growing from the start: $growing")
            repeat(40) {
                mainClock.advanceTimeByFrame()
                val pixels = row()
                val bar = bounds(LEVEL_BAR_GRAPHIC_TAG)
                val y = (bar.top + 12 * density.density).toInt()
                val outside = (0 until bar.left.toInt()).any { x ->
                    distance(pixels[x, y], colors.background) > 0.02f
                } || (bar.right.toInt() until pixels.width).any { x ->
                    distance(pixels[x, y], colors.background) > 0.02f
                }
                assertFalse(outside, "frame $it draws past the bar")
            }
            settle()
            assertContentEquals(expectedPast, row().buffer)
        }
    }

    @Test
    fun `right-to-left hiding shrinks and showing grows from the right`() = runComposeUiTest {
        direction = LayoutDirection.Rtl
        render(bar("used" to 16.0))
        assertEquals(0.5, primaryEnd(), 0.01)
        change(bar("used" to 16.0, hidden = setOf("used")), millis = 60)
        assertEquals(colors.primary, barColor(0.02), "near the start at full opacity")
        val shrinking = primaryEnd()
        assertTrue(shrinking > 0.02 && shrinking < 0.48, "partway: $shrinking")
        assertEquals(colors.surfaceContainerHighest, barColor(0.48), "the end has moved in")
        settle()
        assertEquals(colors.surfaceContainerHighest, barColor(0.02))
        change(bar("used" to 16.0), millis = 60)
        assertEquals(colors.primary, barColor(0.02), "near the start at full opacity")
        val growing = primaryEnd()
        assertTrue(growing > 0.02 && growing < 0.48, "growing from the start: $growing")
        assertEquals(colors.surfaceContainerHighest, barColor(0.48), "the end has not arrived")
        settle()
        assertEquals(0.5, primaryEnd(), 0.01)
    }

    @Test
    fun `an added Level starts at its value and a removed one goes at once`() = runComposeUiTest {
        render(bar("budget" to 24.0))
        change(bar("used" to 8.0, "budget" to 24.0))
        assertEquals(colors.primary, barColor(0.2))
        assertEquals(colors.secondary, barColor(0.5), "the other Level takes its new colour at once")
        change(bar("budget" to 24.0))
        assertEquals(colors.primary, barColor(0.2))
        assertEquals(colors.primary, barColor(0.7))
    }

    @Test
    fun `reordered Levels keep their moving values`() = runComposeUiTest {
        render(bar("used" to 8.0, "budget" to 28.0))
        change(bar("used" to 20.0, "budget" to 28.0), millis = 80)
        val moving = primaryEnd()
        change(bar("budget" to 28.0, "used" to 20.0))
        assertEquals(0.875, primaryEnd(), 0.03, "Budget is on top in the first colour")
        change(bar("used" to 20.0, "budget" to 28.0))
        assertTrue(primaryEnd() in moving..0.62, "Used went on from $moving: ${primaryEnd()}")
    }

    @Test
    fun `another bar in the same place does not animate`() = runComposeUiTest {
        render(bar("used" to 8.0))
        change(bar("used" to 24.0, id = "disk"))
        assertEquals(0.75, primaryEnd(), 0.01)
    }

    @Test
    fun `scrolling back into view does not animate`() = runComposeUiTest {
        model = bar("used" to 8.0)
        mainClock.autoAdvance = false
        setContent {
            Themed {
                LazyColumn(Modifier.width(332.dp).height(160.dp).testTag("list")) {
                    item(key = "bar") { Row(model) }
                    items((1..12).toList()) { Box(Modifier.fillMaxWidth().height(80.dp)) }
                }
            }
        }
        mainClock.autoAdvance = true
        onNodeWithTag("list").performScrollToIndex(12)
        waitForIdle()
        onNodeWithTag(ROW).assertDoesNotExist()
        mainClock.autoAdvance = false
        model = bar("used" to 24.0)
        onNodeWithTag("list").performScrollToIndex(0)
        mainClock.advanceTimeByFrame()
        assertEquals(0.75, primaryEnd(), 0.01)
    }

    @Test
    fun `restored hidden Levels are hidden from the first frame`() = runComposeUiTest {
        val rowOwned = bar("used" to 64.0, "budget" to 4.0, end = 8.0).copy(hiddenLevelIds = null, onToggleLevel = null)
        var registry by mutableStateOf(SaveableStateRegistry(null) { true })
        model = rowOwned
        setContent {
            Themed {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { if (rowShown) Row(model) }
            }
        }
        onNodeWithTag(LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX + "used").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        val saved = runOnIdle { registry.performSave() }
        rowShown = false
        waitForIdle()
        mainClock.autoAdvance = false
        registry = SaveableStateRegistry(saved) { true }
        rowShown = true
        mainClock.advanceTimeByFrame()
        val first = row().buffer
        val item = onNodeWithTag(LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX + "used").fetchSemanticsNode()
        assertEquals(ToggleableState.Off, item.config[SemanticsProperties.ToggleableState])
        settle()
        assertContentEquals(row().buffer, first)
    }

    @Test
    fun `changed texts crossfade without moving the row or reading twice`() = runComposeUiTest {
        render(bar("used" to 40.0))
        val height = bounds(ROW).height
        val target = bar("used" to 40.0, end = 32.0, endLabel = "32 GB installed", valueText = "40 GB")
        change(target)
        val end = bounds(LEVEL_BAR_END_LABEL_TAG).center.x
        val widths = (1..20).map {
            mainClock.advanceTimeByFrame()
            val label = bounds(LEVEL_BAR_END_LABEL_TAG)
            assertEquals(end, label.center.x, 1.5f, "the end label keeps its centre")
            assertTrue(label.right <= bounds(LEVEL_BAR_GRAPHIC_TAG).right, "the end label stays inside the bar")
            assertEquals(height, bounds(ROW).height)
            val item = onNodeWithTag(LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX + "used").fetchSemanticsNode()
            assertEquals(listOf("used", "40 GB"), item.config[SemanticsProperties.Text].map { it.text })
            val node = onNodeWithTag(LEVEL_BAR_GRAPHIC_TAG).fetchSemanticsNode()
            assertEquals(listOf("0 GB, 32 GB installed"), node.config[SemanticsProperties.ContentDescription])
            label.width
        }
        assertTrue(widths.distinct().size > 3, "the end label's size moves: $widths")
        settle()
        assertFalse(widths.first() >= bounds(LEVEL_BAR_END_LABEL_TAG).width)
    }

    @Test
    fun `a growing legend text shows whole while its size catches up`() {
        fun item(label: String, value: String) = bar("used" to 8.0).let {
            it.copy(levels = listOf(Level("used", label, 8.0, value)).toImmutableList())
        }
        val growing = listOf(
            item("Used", "6 GB") to item("Used", "1,064 GB in total"),
            item("Used", "") to item("Used by applications", ""),
        )
        growing.forEach { (from, to) ->
            runComposeUiTest {
                render(from)
                change(to, millis = 96)
                val partway = legendInkEnd()
                val width = bounds(LEGEND_ITEM).width
                settle()
                assertTrue(width < bounds(LEGEND_ITEM).width - 8, "the item is still growing")
                assertEquals(legendInkEnd(), partway, "the end of the incoming text")
            }
        }
    }

    @Test
    fun `a growing end label draws nothing past the bar`() = runComposeUiTest {
        render(bar("used" to 8.0))
        change(bar("used" to 8.0, endLabel = "32 GB installed in total"))
        repeat(20) {
            mainClock.advanceTimeByFrame()
            val pixels = row()
            val bar = bounds(LEVEL_BAR_GRAPHIC_TAG)
            val outside = (bar.right.toInt() until pixels.width).any { x ->
                (bounds(LEVEL_BAR_END_LABEL_TAG).top.toInt() until bar.bottom.toInt()).any { y ->
                    distance(pixels[x, y], colors.background) > 0.02f
                }
            }
            assertFalse(outside, "frame $it")
        }
    }

    @Test
    fun `right-to-left moves the end label the other way`() = runComposeUiTest {
        direction = LayoutDirection.Rtl
        render(bar("used" to 24.0))
        val farLabel = bounds(LEVEL_BAR_END_LABEL_TAG).left
        change(bar("used" to 40.0), millis = 100)
        val moving = bounds(LEVEL_BAR_END_LABEL_TAG).left
        settle()
        val settled = bounds(LEVEL_BAR_END_LABEL_TAG).left
        assertTrue(moving > farLabel + 2 && moving < settled - 2, "$farLabel, $moving, $settled")
        val bar = bounds(LEVEL_BAR_GRAPHIC_TAG)
        assertEquals(bar.right - 0.8f * bar.width, bounds(LEVEL_BAR_END_LABEL_TAG).center.x, 1.5f)
    }

}

private const val ROW = "row"
private const val LEGEND_ITEM = LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX + "used"
