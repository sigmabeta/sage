package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The row arrow buttons on [HorizontalScroller]: a 400 dp row of 100 dp wide, 80 dp tall cards,
 * 8 dp apart with a 16 dp side margin. The clear area runs from 56 to 344.
 */
@OptIn(ExperimentalTestApi::class)
class HorizontalScrollerRowArrowsUiTest {
    private class Card(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private var colors: ColorScheme? = null
    private var cards by mutableStateOf<List<ListModel>>(emptyList())
    private var cardHeight by mutableStateOf(ROW_HEIGHT)
    private val cardClicks = mutableListOf<Long>()

    private val renderers = SageRenderers(
        contentFor = { model ->
            if (model is Card) {
                { _, _, _, modifier, _ ->
                    Box(modifier) {
                        Box(
                            Modifier
                                .width(CARD_WIDTH)
                                .height(cardHeight)
                                .background(CARD_COLOR)
                                .testTag("card-${model.dataId}")
                                .clickable { cardClicks += model.dataId },
                        )
                    }
                }
            } else {
                null
            }
        },
    )

    private fun ComposeUiTest.showRow(
        count: Int = COUNT,
        direction: LayoutDirection = LayoutDirection.Ltr,
        height: Dp = ROW_HEIGHT,
    ) {
        cardHeight = height
        cards = List(count) { Card(it.toLong()) }
        cardClicks.clear()
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                MaterialTheme {
                    colors = MaterialTheme.colorScheme
                    ProvideSageRenderers(
                        stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                        renderers = renderers,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = ROW_WIDTH, height = 200.dp)
                                .background(Color.White)
                                .testTag(HOST),
                        ) {
                            HorizontalScroller(
                                model = HorizontalScrollerListModel(0L, cards.toImmutableList()),
                                actionSink = ActionSink { },
                                showDebug = false,
                                modifier = Modifier.testTag(SCROLLER),
                                padding = PaddingValues(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.px(dp: Float): Float = dp * density.density

    private fun ComposeUiTest.settle() {
        waitForIdle()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
    }

    private fun ComposeUiTest.moveMouse(xDp: Float, yDp: Float) {
        val offset = Offset(px(xDp), px(yDp))
        onNodeWithTag(HOST).performMouseInput { moveTo(offset) }
        settle()
    }

    private fun ComposeUiTest.clickAt(xDp: Float, yDp: Float) {
        val offset = Offset(px(xDp), px(yDp))
        onNodeWithTag(HOST).performMouseInput {
            moveTo(offset)
            press()
            release()
        }
        settle()
    }

    private fun ComposeUiTest.scrollBy(deltaDp: Float) {
        onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) {
            assertTrue(it(deltaDp, 0f), "the row accepted the scroll")
        }
        settle()
    }

    private fun blend(base: Color, top: Color, alpha: Float): Color = Color(
        red = base.red * (1f - alpha) + top.red * alpha,
        green = base.green * (1f - alpha) + top.green * alpha,
        blue = base.blue * (1f - alpha) + top.blue * alpha,
        alpha = base.alpha,
    )

    private fun ComposeUiTest.rowPixels(): PixelMap = onNodeWithTag(SCROLLER).captureToImage().toPixelMap()

    private fun ComposeUiTest.isButtonFillAt(xDp: Float, yDp: Float): Boolean {
        val pixels = rowPixels()
        val d = density.density
        val x = (xDp * d).roundToInt().coerceIn(0, pixels.width - 1)
        val y = (yDp * d).roundToInt().coerceIn(0, pixels.height - 1)
        val pixel = pixels[x, y]
        val scheme = checkNotNull(colors)
        val hoverFill = blend(scheme.inverseSurface, scheme.inverseOnSurface, 0.08f)
        return channelsNearlyEqual(scheme.inverseSurface, pixel, 8) ||
            channelsNearlyEqual(hoverFill, pixel, 8)
    }

    private fun ComposeUiTest.assertLeftButton(shown: Boolean, message: String) {
        assertEquals(shown, isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), message)
    }

    private fun ComposeUiTest.assertRightButton(shown: Boolean, message: String) {
        assertEquals(shown, isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), message)
    }

    @Test
    fun `buttons follow the mouse and the scroll position`() = runComposeUiTest {
        showRow()
        moveMouse(200f, OUTSIDE_Y)
        assertFalse(isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), "at rest there is no previous button")
        assertFalse(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "at rest there is no next button")

        moveMouse(200f, BTN_Y)
        assertFalse(isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), "at the start there is no previous button")
        assertTrue(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "at the start there is a next button")

        scrollBy(300f)
        assertTrue(isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), "in the middle there is a previous button")
        assertTrue(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "in the middle there is a next button")

        scrollBy(5_000f)
        assertTrue(isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), "at the end there is a previous button")
        assertFalse(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "at the end there is no next button")

        moveMouse(200f, OUTSIDE_Y)
        assertFalse(isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), "leaving the row hides the previous button")
        assertFalse(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "leaving the row hides the next button")
    }

    @Test
    fun `a row that fits shows no buttons`() = runComposeUiTest {
        showRow(count = 3)
        moveMouse(200f, BTN_Y)
        assertFalse(isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), "nothing to scroll back to")
        assertFalse(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "nothing to scroll forward to")
    }

    @Test
    fun `touch contact fades the buttons out and the next mouse move brings them back`() = runComposeUiTest {
        showRow()
        scrollBy(300f)
        moveMouse(200f, BTN_Y)
        assertTrue(isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), "previous shown before touch")
        assertTrue(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "next shown before touch")

        onNodeWithTag(SCROLLER).performTouchInput {
            down(center)
            up()
        }
        settle()
        assertFalse(isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), "touch fades the previous button out")
        assertFalse(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "touch fades the next button out")

        moveMouse(210f, BTN_Y)
        assertTrue(isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), "the next mouse movement brings previous back")
        assertTrue(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "the next mouse movement brings next back")
    }

    @Test
    fun `a click at the end stays on a disabled button that swallows the next click`() = runComposeUiTest {
        showRow(count = 8)
        scrollBy(432f)
        moveMouse(RIGHT_CENTER_X, BTN_Y)
        assertTrue(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "next button is shown near the end")

        clickAt(RIGHT_CENTER_X, BTN_Y)
        assertTrue(cardClicks.isEmpty(), "the first click scrolls and does not open the card under the button")
        val cardAtEnd = onNodeWithTag("card-7").getBoundsInRoot().left
        assertTrue(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "the disabled button stays under the pointer")

        clickAt(RIGHT_CENTER_X, BTN_Y)
        assertTrue(cardClicks.isEmpty(), "the disabled button swallows the extra click")
        assertEquals(cardAtEnd, onNodeWithTag("card-7").getBoundsInRoot().left, "the row stays at its end")

        moveMouse(200f, BTN_Y)
        assertFalse(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "leaving the button fades it out")

        moveMouse(RIGHT_CENTER_X, BTN_Y)
        assertFalse(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "returning to where the disabled button was shows none")
    }

    @Test
    fun `a button fading out for another reason takes no clicks`() = runComposeUiTest {
        showRow(count = 8)
        scrollBy(432f)
        moveMouse(RIGHT_CENTER_X, BTN_Y)
        clickAt(RIGHT_CENTER_X, BTN_Y)
        assertTrue(cardClicks.isEmpty(), "scrolling to the end does not click the card")

        mainClock.autoAdvance = false
        onNodeWithTag(HOST).performMouseInput {
            moveTo(Offset(px(300f), px(BTN_Y)))
        }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        onNodeWithTag(HOST).performMouseInput {
            moveTo(Offset(px(RIGHT_CENTER_X), px(BTN_Y)))
            press()
            release()
        }
        mainClock.advanceTimeByFrame()
        mainClock.autoAdvance = true
        settle()

        assertEquals(listOf(7L), cardClicks, "the click goes through the fading button to the card underneath")
    }

    @Test
    fun `right to left puts next on the left and mirrors the scroll`() = runComposeUiTest {
        showRow(direction = LayoutDirection.Rtl)
        moveMouse(200f, BTN_Y)
        assertTrue(isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), "next is on the physical left at the start")
        assertFalse(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "previous is hidden at the start")

        val before = onNodeWithTag("card-2").getBoundsInRoot().left
        clickAt(LEFT_CENTER_X, BTN_Y)
        assertTrue(isButtonFillAt(LEFT_SAMPLE_X, BTN_Y), "after one step next is still on the left")
        assertTrue(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "after one step previous is on the right")

        val moved = onNodeWithTag("card-2").getBoundsInRoot().left
        assertTrue(moved > before + 200.dp, "next moves the row forward in right to left: $before to $moved")

        clickAt(RIGHT_CENTER_X, BTN_Y)
        val returned = onNodeWithTag("card-2").getBoundsInRoot().left
        assertTrue(returned < moved - 200.dp, "previous moves the row back: $moved to $returned")
    }

    @Test
    fun `buttons add no semantics nodes or focus stops and clicking one does not move focus`() = runComposeUiTest {
        showRow()
        moveMouse(200f, OUTSIDE_Y)
        scrollBy(300f)
        val restNodes = semanticsNodeCount()
        val restFocusable = focusableCount()

        moveMouse(200f, BTN_Y)
        assertTrue(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "buttons are visible")
        assertEquals(
            restNodes,
            semanticsNodeCount(),
            "no extra accessible semantics nodes while the buttons are visible",
        )
        assertEquals(restFocusable, focusableCount(), "no extra focus stops while the buttons are visible")

        onNodeWithTag("card-4").requestFocus()
        onNodeWithTag("card-4").assertIsFocused()
        clickAt(RIGHT_CENTER_X, BTN_Y)
        onNodeWithTag("card-4").assertIsFocused()
    }

    @Test
    fun `showing the buttons does not change the row height or card positions`() = runComposeUiTest {
        showRow()
        moveMouse(200f, OUTSIDE_Y)
        scrollBy(300f)
        val restBounds = onNodeWithTag(SCROLLER).getBoundsInRoot()
        val restHeight = restBounds.bottom - restBounds.top
        val restCard = onNodeWithTag("card-4").getBoundsInRoot()

        moveMouse(200f, BTN_Y)
        assertTrue(isButtonFillAt(RIGHT_SAMPLE_X, BTN_Y), "a button is visible")
        val shownBounds = onNodeWithTag(SCROLLER).getBoundsInRoot()
        assertEquals(restHeight, shownBounds.bottom - shownBounds.top, "row height unchanged")
        assertEquals(
            restCard.left,
            onNodeWithTag("card-4").getBoundsInRoot().left,
            "card positions unchanged by button presence",
        )
    }

    @Test
    fun `a short row keeps its height and shrinks the circle to the row height`() = runComposeUiTest {
        showRow(height = 32.dp)
        moveMouse(200f, 16f)
        val bounds = onNodeWithTag(SCROLLER).getBoundsInRoot()
        assertEquals(
            32.dp,
            bounds.bottom - bounds.top,
            "a short row keeps its height with buttons shown",
        )
        val d = density.density
        val pixels = rowPixels()
        val scheme = checkNotNull(colors)
        // A 32 dp circle sits 8 dp in from the row edge: its centre is 16 dp from the edge.
        val shortCenterX = 400f - 8f - 16f
        val x = (shortCenterX * d).roundToInt() - (13f * d).roundToInt()
        val y = (16f * d).roundToInt()
        val pixel = pixels.coerceAt(x, y)
        assertTrue(
            channelsNearlyEqual(scheme.inverseSurface, pixel, 8),
            "the 32 dp circle is drawn at the row height: got $pixel",
        )
        val outside = pixels.coerceAt((shortCenterX * d).roundToInt() - (17f * d).roundToInt(), y)
        assertFalse(
            channelsNearlyEqual(scheme.inverseSurface, outside, 8),
            "the circle does not stay 40 dp tall in a 32 dp row",
        )
    }

    private fun PixelMap.coerceAt(x: Int, y: Int): Color =
        this[x.coerceIn(0, width - 1), y.coerceIn(0, height - 1)]

    private fun ComposeUiTest.semanticsNodeCount(): Int =
        onAllNodes(
            SemanticsMatcher("accessible semantics node") {
                it.config.getOrNull(SemanticsProperties.HideFromAccessibility) == null
            },
        ).fetchSemanticsNodes().size

    private fun ComposeUiTest.focusableCount(): Int =
        onAllNodes(
            SemanticsMatcher("focusable") { it.config.getOrNull(SemanticsActions.RequestFocus) != null },
        ).fetchSemanticsNodes().size

    private companion object {
        const val HOST = "row-arrow-host"
        const val SCROLLER = "row-arrow-scroller"
        const val COUNT = 12
        const val LEFT_CENTER_X = 28f
        const val RIGHT_CENTER_X = 372f
        const val LEFT_SAMPLE_X = 42f
        const val RIGHT_SAMPLE_X = 358f
        const val BTN_Y = 40f
        const val OUTSIDE_Y = 150f
        val ROW_WIDTH = 400.dp
        val CARD_WIDTH = 100.dp
        val ROW_HEIGHT = 80.dp
        val CARD_COLOR = Color(0xFFD0D0D0)
    }
}
