package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MainTestClock
import androidx.compose.ui.test.MouseInjectionScope
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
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
import kotlin.test.assertEquals

/**
 * A 1040 dp [HorizontalScroller] of 240 by 80 dp cards, 8 dp apart, at the top of a taller host.
 *
 * Positions are in dp along the row from its logical start, so a test reads the same in both layout
 * directions. The density is fixed at a half so the row fits any test window and every edge is a whole pixel.
 */
@OptIn(ExperimentalTestApi::class)
internal class RowArrowsHost(
    private val test: ComposeUiTest,
    private val count: Int,
    private val padding: Dp = 16.dp,
    private val direction: LayoutDirection = LayoutDirection.Ltr,
    private val animationScale: Float = 1f,
    private val hostModifier: Modifier = Modifier,
) {
    private class Card(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    val cardClicks = mutableListOf<Long>()

    private lateinit var colors: ColorScheme

    private val renderers = SageRenderers(
        contentFor = { model ->
            if (model is Card) {
                { _, _, _, modifier, _ ->
                    Box(modifier) {
                        Box(
                            Modifier
                                .size(width = CARD_WIDTH.dp, height = 80.dp)
                                .background(Color.LightGray)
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

    fun show() {
        val model = HorizontalScrollerListModel(0L, List(count) { Card(it.toLong()) }.toImmutableList())
        test.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides direction,
                LocalDensity provides Density(DENSITY),
                LocalAnimationScale provides animationScale,
            ) {
                MaterialTheme {
                    colors = MaterialTheme.colorScheme
                    ProvideSageRenderers(
                        MapStringProvider(SageComponentStrings.english) { it.toString() },
                        renderers,
                    ) {
                        Box(hostModifier.size(width = ROW_WIDTH.dp, height = 200.dp).testTag(HOST)) {
                            HorizontalScroller(
                                model = model,
                                actionSink = ActionSink { },
                                showDebug = false,
                                modifier = Modifier,
                                padding = PaddingValues(horizontal = padding),
                            )
                        }
                    }
                }
            }
        }
        settle()
    }

    fun settle() {
        test.waitForIdle()
        test.mainClock.advanceTimeBy(1_000)
        test.waitForIdle()
    }

    /** The point [x] dp along the row and [y] dp down, for the mouse and touch blocks. */
    fun at(x: Float, y: Float = MIDDLE_Y): Offset {
        val physicalX = if (direction == LayoutDirection.Ltr) x else ROW_WIDTH - x
        return Offset(physicalX, y) * DENSITY
    }

    fun mouse(block: MouseInjectionScope.() -> Unit) {
        test.onNodeWithTag(HOST).performMouseInput(block)
    }

    fun touch(block: TouchInjectionScope.() -> Unit) {
        test.onNodeWithTag(HOST).performTouchInput(block)
    }

    /** Rests the mouse on the row, off both buttons, until the arrows have faded in. */
    fun hoverRow() {
        mouse { moveTo(at(500f)) }
        settle()
    }

    fun click(x: Float, y: Float = MIDDLE_Y) {
        mouse {
            moveTo(at(x, y))
            press()
            release()
        }
    }

    /** Moves onto the button, waits for it, then clicks it and lets the row settle. */
    fun step(buttonX: Float) {
        mouse { moveTo(at(buttonX)) }
        settle()
        click(buttonX)
        settle()
    }

    /** Where the start edge of [card] is along the row, or null while it is not composed. */
    fun startOrNull(card: Int): Float? {
        if (test.onAllNodesWithTag("card-$card").fetchSemanticsNodes().isEmpty()) return null
        val bounds = test.onNodeWithTag("card-$card").getUnclippedBoundsInRoot()
        return if (direction == LayoutDirection.Ltr) bounds.left.value else ROW_WIDTH - bounds.right.value
    }

    fun start(card: Int): Float = checkNotNull(startOrNull(card)) { "card $card is not composed" }

    fun assertStart(card: Int, expected: Float, message: String) {
        assertEquals(expected, start(card), TOLERANCE, message)
    }

    /** How many row arrows are composed, fading ones included. */
    fun arrowCount(): Int = test.onAllNodes(
        SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility),
        useUnmergedTree = true,
    ).fetchSemanticsNodes().size

    /** The colour drawn inside the circle centred at [buttonX], beside its icon. */
    fun buttonColor(buttonX: Float): Color {
        val point = at(buttonX - 15f)
        return test.onNodeWithTag(HOST).captureToImage().toPixelMap()[point.x.roundToInt(), point.y.roundToInt()]
    }

    val clock: MainTestClock get() = test.mainClock

    val restingFill: Color get() = colors.inverseSurface

    companion object {
        const val PREVIOUS_X = 28f
        const val NEXT_X = 1012f
        const val MIDDLE_Y = 40f
        const val CARD_WIDTH = 240f
        const val ROW_WIDTH = 1040f

        /** The clear area: the row less 56 dp at each end. */
        const val CLEAR_START = 56f
        const val CLEAR_END = 984f

        /** One pixel. */
        const val TOLERANCE = 2f
        private const val DENSITY = 0.5f
        private const val HOST = "row-arrows-host"
    }
}
