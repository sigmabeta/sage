package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LevelBarVisibilityMotionUiTest : LevelBarMotionTestBase() {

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
}
