package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.Level
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Sizes, colours and text changes of the Level Bar row, dense enough for text to reach its full colour. */
@OptIn(ExperimentalTestApi::class)
class LevelBarAppearanceUiTest {
    private var model by mutableStateOf(bar())
    private lateinit var colors: ColorScheme

    private fun bar(title: String? = "Memory", startLabel: String = "0 GB") = LevelBarListModel(
        levelBarId = "memory",
        title = title,
        levels = persistentListOf(
            Level(id = "used", label = "Used", value = 8.0, valueText = "8 GB"),
            Level(id = "budget", label = "Budget", value = 24.0, valueText = "24 GB"),
        ),
        end = 32.0,
        startLabel = startLabel,
        endLabel = "32 GB",
        hiddenLevelIds = persistentSetOf(),
        onToggleLevel = { SageAction.Noop },
    )

    private fun ComposeUiTest.render(initial: LevelBarListModel, width: Dp = 412.dp, density: Float = DENSITY) {
        model = initial
        mainClock.autoAdvance = false
        setContent {
            MaterialTheme {
                colors = MaterialTheme.colorScheme
                ProvideSageRenderers(MapStringProvider(SageComponentStrings.english) { it.toString() }) {
                    CompositionLocalProvider(LocalDensity provides Density(density)) {
                        Box(Modifier.width(width).background(colors.background).testTag(ROW)) {
                            LevelBarListItem(model, ActionSink { }, Modifier, PaddingValues(horizontal = 16.dp))
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.row(): PixelMap = onNodeWithTag(ROW).captureToImage().toPixelMap()

    private fun ComposeUiTest.bounds(tag: String): Rect = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun PixelMap.colorsIn(area: Rect): List<Color> =
        (area.top.toInt() until area.bottom.toInt()).flatMap { y ->
            (area.left.toInt() until area.right.toInt()).map { x -> this[x, y] }
        }

    private fun ComposeUiTest.textBounds(text: String): Rect =
        onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test
    fun `a hidden Level's legend item has a hollow swatch and quieter texts`() = runComposeUiTest {
        render(bar().copy(hiddenLevelIds = persistentSetOf("used")))
        val pixels = row()
        val item = bounds(LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX + "used")
        val middle = item.center.y.toInt()
        val swatchStart = item.left + 8 * DENSITY
        assertEquals(colors.primary, pixels[(swatchStart + 1 * DENSITY).toInt(), middle], "the swatch's border")
        assertEquals(colors.background, pixels[(swatchStart + 6 * DENSITY).toInt(), middle], "inside the swatch")
        assertTextColor("Used", colors.onSurfaceVariant, not = colors.onBackground, pixels)
        assertTextColor("8 GB", colors.onSurfaceVariant, not = colors.onTertiaryContainer, pixels)
        assertTextColor("Budget", colors.onBackground, not = colors.onSurfaceVariant, pixels)
        assertTextColor("24 GB", colors.onTertiaryContainer, not = colors.onSurfaceVariant, pixels)
    }

    private fun ComposeUiTest.assertTextColor(text: String, color: Color, not: Color, pixels: PixelMap) {
        val drawn = pixels.colorsIn(textBounds(text))
        assertTrue(color in drawn, "$text is drawn in $color")
        assertFalse(not in drawn, "$text is not drawn in $not")
    }

    @Test
    fun `a 2 dp gap follows a Level's end`() = runComposeUiTest {
        render(bar())
        val graphic = bounds(LEVEL_BAR_GRAPHIC_TAG)
        val pixels = row()
        val middle = (graphic.top + 12 * DENSITY).toInt()
        val end = (graphic.left + graphic.width / 4).toInt()
        val gap = (2 * DENSITY).toInt()
        assertEquals(colors.primary, pixels[end - 1, middle], "Used")
        assertEquals(
            List(gap) { colors.background } + colors.secondary,
            (end..end + gap).map { pixels[it, middle] },
            "the gap, then Budget",
        )
    }

    @Test
    fun `a narrow Level's end is rounded by half its width`() = runComposeUiTest {
        val narrow = Level(id = "used", label = "Used", value = 4.0, valueText = "4 GB")
        render(bar().copy(levels = persistentListOf(narrow)), width = 64.dp, density = 8f)
        val graphic = bounds(LEVEL_BAR_GRAPHIC_TAG)
        assertEquals(32 * 8f, graphic.width, "the Level is 4 dp wide")
        val pixels = row()
        val radius = 2 * 8f
        (2..12).forEach { line ->
            val y = (graphic.top + 4 * 8f).toInt() + line
            // The bar's own corner hides the first columns, and the gap clears what is past the end.
            val end = (20..40).first { !channelsNearlyEqual(colors.primary, pixels[graphic.left.toInt() + it, y], 85) }
            val fromCentre = radius - line - 0.5f
            val arc = radius + sqrt(radius * radius - fromCentre * fromCentre)
            assertEquals(arc, end.toFloat(), 1f, "the end of line $line")
        }
    }

    @Test
    fun `a changed title crossfades`() = runComposeUiTest {
        render(bar())
        assertCrossfades(to = bar(title = "Storage")) {
            Rect(0f, 0f, bounds(ROW).right, bounds(LEVEL_BAR_GRAPHIC_TAG).top)
        }
    }

    @Test
    fun `a changed start label crossfades`() = runComposeUiTest {
        render(bar())
        assertCrossfades(to = bar(startLabel = "9 GB")) {
            val graphic = bounds(LEVEL_BAR_GRAPHIC_TAG)
            Rect(graphic.left, bounds(LEVEL_BAR_START_LABEL_TAG).top, graphic.center.x, graphic.bottom)
        }
    }

    private fun ComposeUiTest.assertCrossfades(to: LevelBarListModel, area: ComposeUiTest.() -> Rect) {
        val before = row().colorsIn(area())
        model = to
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(64)
        val partway = row().colorsIn(area())
        mainClock.advanceTimeBy(5_000)
        val after = row().colorsIn(area())
        fun fading(from: List<Color>, other: List<Color>) = partway.indices.count {
            from[it] != colors.background && other[it] == colors.background &&
                partway[it] != from[it] && partway[it] != colors.background
        }
        assertTrue(fading(before, after) > 20, "the old text still shows, faintly")
        assertTrue(fading(after, before) > 20, "the new text already shows, faintly")
    }

    @Test
    fun `the row is 132 dp high with a title and 100 dp without`() {
        listOf("Memory" to 132f, null to 100f).forEach { (title, height) ->
            runComposeUiTest {
                val pixelDensity = density.density
                render(bar(title = title), width = 360.dp, density = pixelDensity)
                val expectedPx = height * pixelDensity
                val actualPx = bounds(ROW).height
                assertTrue(
                    kotlin.math.abs(actualPx - expectedPx) < 1f,
                    "title $title: expected $expectedPx px, was $actualPx px",
                )
            }
        }
    }

    private companion object {
        const val ROW = "row"
        const val DENSITY = 4f
    }
}
