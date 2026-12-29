package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.Level
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Where the legend draws while one of its texts grows, with free space around the row. */
@OptIn(ExperimentalTestApi::class)
class LevelBarLegendOverflowUiTest {
    private var model by mutableStateOf(bar("Used" to "6 GB"))
    private var fontScale = 1f
    private var background = Color.Unspecified
    private var pixelDensity = 1f

    private fun bar(vararg levels: Pair<String, String>) = LevelBarListModel(
        levelBarId = "memory",
        levels = levels.mapIndexed { index, (label, valueText) ->
            Level("level-$index", label, value = 8.0, valueText = valueText)
        }.toImmutableList(),
        end = 32.0,
        startLabel = "0 GB",
        endLabel = "32 GB",
    )

    private fun ComposeUiTest.render(
        initial: LevelBarListModel,
        direction: LayoutDirection,
        width: Int,
        keyboard: Boolean = false,
    ) {
        model = initial
        mainClock.autoAdvance = false
        var keyboardRequested = false
        var inputModes: InputModeManager? = null
        setContent {
            MaterialTheme {
                background = MaterialTheme.colorScheme.background
                ProvideSageRenderers(MapStringProvider(SageComponentStrings.english) { it.toString() }) {
                    BoxWithConstraints {
                        val host = LocalDensity.current
                        val requiredWidth = (width + HORIZONTAL_MARGINS).toFloat()
                        val density = Density(
                            density = minOf(host.density, constraints.maxWidth / requiredWidth),
                            fontScale = fontScale,
                        )
                        pixelDensity = density.density
                        CompositionLocalProvider(
                            LocalLayoutDirection provides direction,
                            LocalDensity provides density,
                        ) {
                            if (keyboard) {
                                val manager = LocalInputModeManager.current
                                inputModes = manager
                                keyboardRequested = manager.requestInputMode(InputMode.Keyboard)
                            }
                            val margins = Modifier.padding(start = 80.dp, end = 80.dp, bottom = 80.dp)
                            Box(Modifier.testTag(HOST).background(background).then(margins)) {
                                Box(Modifier.width(width.dp)) {
                                    LevelBarListItem(model, ActionSink { }, Modifier, PaddingValues(horizontal = 16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (keyboard) {
            waitForIdle()
            assertTrue(
                keyboardRequested || inputModes?.inputMode == InputMode.Keyboard,
                "keyboard input mode was refused and inputMode is ${inputModes?.inputMode}",
            )
        }
    }

    private fun ComposeUiTest.host(): PixelMap = onNodeWithTag(HOST).captureToImage().toPixelMap()

    private fun ComposeUiTest.bounds(tag: String): Rect = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.item(index: Int): Rect = bounds(LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX + "level-$index")

    /** The columns with anything drawn at the height of the legend's first item. */
    private fun ComposeUiTest.legendInk(): IntRange {
        val pixels = host()
        val item = item(0)
        val columns = (0 until pixels.width).filter { x ->
            (item.top.toInt() until item.bottom.toInt()).any { y -> pixels[x, y] != background }
        }
        return columns.first()..columns.last()
    }

    private fun ComposeUiTest.assertInsideWhileGrowing(to: LevelBarListModel) {
        model = to
        val bar = bounds(LEVEL_BAR_GRAPHIC_TAG)
        val outset = 8 * pixelDensity
        repeat(30) { frame ->
            mainClock.advanceTimeByFrame()
            val ink = legendInk()
            // Ink may fill a pixel the outset only partly covers, so round the limits outward.
            assertTrue(
                ink.first >= floor(bar.left - outset).toInt(),
                "frame $frame starts at ${ink.first}, the bar at ${bar.left}",
            )
            assertTrue(
                ink.last < ceil(bar.right + outset).toInt(),
                "frame $frame ends at ${ink.last}, the bar at ${bar.right}",
            )
        }
        mainClock.advanceTimeBy(5_000)
    }

    private fun assertWrapsInside(direction: LayoutDirection) = runComposeUiTest {
        render(bar("Used" to "6 GB", "Reserved" to "10 GB", "Budget" to "20 GB"), direction, width = 264)
        assertEquals(item(0).top, item(1).top, "Reserved is the last item of the first line")
        assertInsideWhileGrowing(
            bar("Used" to "6 GB", "Reserved for other work" to "10 of 64 GB", "Budget" to "20 GB"),
        )
        assertNotEquals(item(0).top, item(1).top, "Reserved wraps in the end")
    }

    @Test
    fun `a growing text that wraps draws nothing past the legend`() = assertWrapsInside(LayoutDirection.Ltr)

    @Test
    fun `right-to-left a growing text that wraps draws nothing past the legend`() =
        assertWrapsInside(LayoutDirection.Rtl)

    @Test
    fun `a growing text between two Levels shows whole`() {
        LayoutDirection.entries.forEach { direction ->
            runComposeUiTest {
                render(bar("Used" to "6 GB", "Budget" to "20 GB"), direction, width = 400)
                val before = item(1)
                model = bar("Used" to "6 GB", "Budget" to "20 GB in total")
                mainClock.advanceTimeByFrame()
                mainClock.advanceTimeBy(96)
                val partway = legendInk()
                val width = item(1).width
                mainClock.advanceTimeBy(5_000)
                assertTrue(width > before.width && width < item(1).width - 8, "$direction: the item is still growing")
                assertEquals(legendInk(), partway, "$direction: the whole incoming text")
            }
        }
    }

    @Test
    fun `a text growing to a second line is not cut below the legend`() = runComposeUiTest {
        fontScale = 2f
        render(bar("Used" to "6 GB"), LayoutDirection.Ltr, width = 264)
        model = bar("Used by applications" to "6 GB")
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(96)
        val legendEnd = item(0).bottom
        val partway = inkBottom()
        mainClock.advanceTimeBy(5_000)
        assertTrue(legendEnd < item(0).bottom - 8, "the legend is still growing: $legendEnd, ${item(0).bottom}")
        assertEquals(inkBottom(), partway, "the second line shows whole")
    }

    /** The last line of the host with anything drawn. */
    private fun ComposeUiTest.inkBottom(): Int {
        val pixels = host()
        return (0 until pixels.height).last { y -> (0 until pixels.width).any { x -> pixels[x, y] != background } }
    }

    @Test
    fun `highlights reach the legend's edge`() {
        LayoutDirection.entries.forEach { direction ->
            listOf("hover", "focus").forEach { state ->
                runComposeUiTest {
                    render(bar("Used" to "6 GB"), direction, width = 264, keyboard = state == "focus")
                    val node = onNodeWithTag(LEVEL_BAR_LEGEND_ITEM_TAG_PREFIX + "level-0")
                    if (state == "hover") {
                        node.performMouseInput { moveTo(center) }
                    } else {
                        node.performSemanticsAction(SemanticsActions.RequestFocus)
                    }
                    mainClock.advanceTimeBy(1_000)
                    val item = item(0)
                    assertEquals(item.left.toInt()..<item.right.toInt(), legendInk(), "$direction $state")
                }
            }
        }
    }

    private companion object {
        const val HOST = "host"
        const val HORIZONTAL_MARGINS = 160
    }
}
