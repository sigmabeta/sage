package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.components.Level
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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
