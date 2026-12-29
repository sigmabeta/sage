package net.sigmabeta.sage.ui.composables

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import net.sigmabeta.sage.components.LevelBarListModel
import kotlin.math.E
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LevelBarVisibilityMotionUiTest : LevelBarMotionTestBase() {
    private fun assertSolidPrimaryStays(
        before: LevelBarListModel,
        after: LevelBarListModel,
        prepare: ComposeUiTest.() -> Unit = {
            render(before)
            settle()
        },
    ) {
        val beforeLine = settledMiddleLine(before)
        val afterLine = settledMiddleLine(after)
        runComposeUiTest {
            // At other densities the edges of the striped part's stripes fall between pixels, so a pixel that is
            // primary before and after can blend while the stripe directions crossfade.
            val checked = if (density.density == 1f) {
                beforeLine.indices
            } else {
                val solidFraction = minOf(solidPrimaryFraction(before), solidPrimaryFraction(after))
                0 until (solidFraction * beforeLine.size).toInt()
            }
            val solid = checked.filter { beforeLine[it] == colors.primary && afterLine[it] == colors.primary }
            assertTrue(solid.isNotEmpty(), "some solid primary pixels exist before and after")
            prepare()
            change(after)
            fun check(frame: String) {
                val line = middleLine()
                val wrong = solid.firstOrNull { line[it] != colors.primary }
                assertTrue(wrong == null, "$frame: x=$wrong changed from primary to ${wrong?.let { line[it] }}")
            }
            check("after the change")
            repeat(46) {
                mainClock.advanceTimeByFrame()
                check("frame $it")
            }
            settle()
            check("settled")
        }
    }

    /**
     * The fraction of the bar covered by the primary Level's solid part, before its first crossing
     * with a lower visible Level or the end value. Striped parts crossfade between directions, so
     * their pixels can blend while a lower Level shows or hides.
     */
    private fun solidPrimaryFraction(model: LevelBarListModel): Double {
        val hidden = model.hiddenLevelIds.orEmpty()
        val visible = model.levels.filterIndexed { index, level -> index == 0 || level.id !in hidden }
        val primary = model.levels.first()
        val scaleEnd = maxOf(model.end, visible.maxOfOrNull { it.value } ?: model.end)
        val crossing = buildList {
            visible.drop(1).forEach { lower ->
                if (lower.value < primary.value) add(maxOf(lower.value, model.start))
            }
            if (primary.value > model.end) add(model.end)
        }.minOrNull()
        val solidEnd = crossing ?: primary.value
        return ((maxOf(solidEnd, model.start) - model.start) / (scaleEnd - model.start)).coerceIn(0.0, 1.0)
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
    fun `a Level hidden and shown again midway turns around without a jump`() {
        val target = bar("used" to 24.0)
        val expected = freshPixels(target)
        runComposeUiTest {
            render(bar("used" to 8.0))
            assertEquals(0.25, primaryEnd(), 0.01)
            change(bar("used" to 24.0, hidden = setOf("used")), millis = 64)
            val shrinking = primaryEnd()
            assertTrue(shrinking > 0.05 && shrinking < 0.25, "shrinking toward the start: $shrinking")
            change(bar("used" to 24.0))
            val turned = primaryEnd()
            // The motion's spring is critically damped (the default damping ratio). From
            // displacement d it moves at most d * sqrt(stiffness) / e per second, so one 16 ms frame
            // moves at most this many bar pixels; reading the drawn end can round across one more
            // whole pixel.
            val omega = sqrt(scaledStiffness(BASE_SLIDE_STIFFNESS, 1f).toDouble())
            val startFraction = 8.0 / 32.0
            val maxFrameFraction = startFraction * omega / E * FRAME_SECONDS
            val barWidth = bounds(LEVEL_BAR_GRAPHIC_TAG).width
            val maxFramePx = floor(maxFrameFraction * barWidth).toInt() + 1
            val shrinkingPx = (shrinking * barWidth).roundToInt()
            val turnedPx = (turned * barWidth).roundToInt()
            assertTrue(
                abs(shrinkingPx - turnedPx) <= maxFramePx,
                "no jump: $shrinkingPx px then $turnedPx px, at most $maxFramePx px in a frame",
            )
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
    }

    @Test
    fun `showing or hiding a lower Level leaves solid primary pixels untouched`() {
        val withBudget = bar("used" to 28.0, "budget" to 8.0)
        val withoutBudget = bar("used" to 28.0, "budget" to 8.0, hidden = setOf("budget"))
        assertSolidPrimaryStays(withBudget, withoutBudget)
        assertSolidPrimaryStays(withoutBudget, withBudget)

        val withReserved = bar("used" to 28.0, "reserved" to 4.0, "budget" to 12.0)
        val withoutReserved = bar("used" to 28.0, "reserved" to 4.0, "budget" to 12.0, hidden = setOf("reserved"))
        assertSolidPrimaryStays(withReserved, withoutReserved)
        assertSolidPrimaryStays(withoutReserved, withReserved)

        val three = bar("used" to 25.0, "reserved" to 10.0, "budget" to 20.0)
        val noBudget = bar("used" to 25.0, "reserved" to 10.0, "budget" to 20.0, hidden = setOf("budget"))
        assertSolidPrimaryStays(three, noBudget)
        assertSolidPrimaryStays(noBudget, three)
    }

    @Test
    fun `a crossing changed while hidden is at its new value on the first shown frame`() {
        val hiddenNew = bar("used" to 28.0, "budget" to 20.0, hidden = setOf("budget"))
        val visibleNew = bar("used" to 28.0, "budget" to 20.0)
        assertSolidPrimaryStays(hiddenNew, visibleNew) {
            render(bar("used" to 28.0, "budget" to 8.0, hidden = setOf("budget")))
            change(hiddenNew)
            repeat(6) { mainClock.advanceTimeByFrame() }
        }
    }

    @Test
    fun `a Level shown again after its fade out turns around from where it is`() = runComposeUiTest {
        render(bar("used" to 16.0))
        change(bar("used" to 16.0, hidden = setOf("used")), millis = 160)
        val shrinking = primaryEnd()
        assertTrue(shrinking > 0.02 && shrinking < 0.45, "still shrinking after the fade out: $shrinking")
        change(bar("used" to 16.0))
        val turned = primaryEnd()
        assertEquals(shrinking, turned, 0.03, "no jump")
        val frames = (1..10).map {
            mainClock.advanceTimeByFrame()
            primaryEnd()
        }
        assertTrue(frames.last() > turned + 0.01, "turned around from $turned: $frames")
        assertTrue(frames.all { it < 0.5 - 0.01 }, "still growing toward its value: $frames")
        settle()
        assertEquals(0.5, primaryEnd(), 0.01)
    }

    @Test
    fun `the cleared gap closes with the shrinking bar`() = runComposeUiTest {
        render(bar("used" to 16.0))
        val bar = bounds(LEVEL_BAR_GRAPHIC_TAG)
        val y = (bar.top + 12 * density.density).toInt()
        val start = bar.left.toInt()
        val gapPx = 2 * density.density
        var sawNarrow = false
        change(bar("used" to 16.0, hidden = setOf("used")))
        repeat(50) { frame ->
            val pixels = row()
            val drawn = (start until bar.right.toInt()).takeWhile { pixels[it, y] == colors.primary }.size
            if (drawn >= 1 && drawn < gapPx.toInt()) {
                sawNarrow = true
                val cleared = (start + drawn until bar.right.toInt())
                    .takeWhile { pixels[it, y] == colors.background }
                    .size
                assertTrue(cleared <= drawn, "gap $cleared wider than Level $drawn at frame $frame")
            }
            mainClock.advanceTimeByFrame()
        }
        assertTrue(sawNarrow, "the Level passed through a width narrower than the gap")
    }

    @Test
    fun `hiding a Level past the end shrinks it while the scale returns`() {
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

    private companion object {
        /** The test clock's frame interval. */
        const val FRAME_SECONDS = 0.016
    }
}
