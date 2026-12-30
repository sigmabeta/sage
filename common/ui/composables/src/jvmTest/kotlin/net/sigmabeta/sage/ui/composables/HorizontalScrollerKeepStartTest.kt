package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Prepending cards to [HorizontalScroller] that rests exactly at its start keeps the row at its
 * start, so the new card shows in the first slot and the existing cards move along. Scrolled at
 * all, the visible cards stay where they are. Cards are 100dp wide, 8dp apart, in a 400dp window.
 */
@OptIn(ExperimentalTestApi::class)
class HorizontalScrollerKeepStartTest {
    private class Card(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private val renderers = SageRenderers(
        contentFor = { model ->
            if (model is Card) {
                { _, _, _, modifier, _ ->
                    Box(modifier) {
                        Box(
                            Modifier
                                .width(CARD_WIDTH)
                                .height(CARD_HEIGHT)
                                .testTag("card-${model.dataId}"),
                        )
                    }
                }
            } else {
                null
            }
        },
    )

    private var cards by mutableStateOf<List<ListModel>>(emptyList())

    private fun ComposeUiTest.render(direction: LayoutDirection = LayoutDirection.Ltr) {
        cards = List(COUNT) { Card(it.toLong()) }
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                    renderers = renderers,
                ) {
                    Box(Modifier.width(WINDOW_WIDTH)) {
                        HorizontalScroller(
                            model = HorizontalScrollerListModel(0L, cards.toImmutableList()),
                            actionSink = ActionSink { },
                            showDebug = false,
                            modifier = Modifier.testTag(SCREEN),
                            padding = PaddingValues(),
                        )
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.startEdge(id: Long, direction: LayoutDirection): Dp {
        val bounds = onNodeWithTag("card-$id").getBoundsInRoot()
        return if (direction == LayoutDirection.Rtl) bounds.right else bounds.left
    }

    private fun ComposeUiTest.endEdge(id: Long, direction: LayoutDirection): Dp {
        val bounds = onNodeWithTag("card-$id").getBoundsInRoot()
        return if (direction == LayoutDirection.Rtl) bounds.left else bounds.right
    }

    private fun ComposeUiTest.prepend(vararg ids: Long) {
        cards = ids.map { Card(it) } + cards
        waitForIdle()
    }

    private fun ComposeUiTest.moveToFront(index: Int) {
        cards = listOf(cards[index]) + cards.filterIndexed { i, _ -> i != index }
        waitForIdle()
    }

    @Test
    fun `a row at its start shows a prepended card in the first slot and moves the old first card along`() =
        runComposeUiTest {
            render()
            waitForIdle()
            val resting = startEdge(0, LayoutDirection.Ltr)

            prepend(100)

            onNodeWithTag("card-100").assertIsDisplayed()
            assertEquals(resting, startEdge(100, LayoutDirection.Ltr), "the new card takes the first slot")
            assertEquals(
                resting + CARD_WIDTH + GAP,
                startEdge(0, LayoutDirection.Ltr),
                "the old first card moves along one card and gap",
            )
        }

    @Test
    fun `a row at its start shows a later card moved to the front in the first slot`() = runComposeUiTest {
        render()
        waitForIdle()
        val resting = startEdge(0, LayoutDirection.Ltr)

        moveToFront(5)

        onNodeWithTag("card-5").assertIsDisplayed()
        assertEquals(resting, startEdge(5, LayoutDirection.Ltr), "the moved card takes the first slot")
        assertEquals(
            resting + CARD_WIDTH + GAP,
            startEdge(0, LayoutDirection.Ltr),
            "the old first card moves along one card and gap",
        )
    }

    @Test
    fun `a row scrolled away keeps its visible cards in place on prepend`() = runComposeUiTest {
        render()
        waitForIdle()
        onNode(hasScrollAction()).performScrollToIndex(5)
        waitForIdle()
        val visible = startEdge(5, LayoutDirection.Ltr)

        prepend(100)

        assertEquals(visible, startEdge(5, LayoutDirection.Ltr), "the card in view does not move")
        onNodeWithTag("card-100").assertDoesNotExist()
    }

    @Test
    fun `a row scrolled partway into its first card keeps its position on prepend`() = runComposeUiTest {
        render()
        waitForIdle()
        val resting = endEdge(0, LayoutDirection.Ltr)
        onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) {
            assertTrue(it(40f, 0f), "the row accepted the horizontal scroll")
        }
        waitForIdle()
        val scrolled = endEdge(0, LayoutDirection.Ltr)
        assertNotEquals(resting, scrolled, "the scroll moved the row off its start")
        onNodeWithTag("card-0").assertIsDisplayed()

        prepend(100)

        assertEquals(scrolled, endEdge(0, LayoutDirection.Ltr), "the partly scrolled first card does not move")
    }

    @Test
    fun `a right-to-left row at its start shows a prepended card in the first slot`() = runComposeUiTest {
        render(LayoutDirection.Rtl)
        waitForIdle()
        val resting = startEdge(0, LayoutDirection.Rtl)

        prepend(100)

        onNodeWithTag("card-100").assertIsDisplayed()
        assertEquals(
            resting,
            startEdge(100, LayoutDirection.Rtl),
            "the new card takes the first slot at the start edge",
        )
        assertEquals(
            resting - CARD_WIDTH - GAP,
            startEdge(0, LayoutDirection.Rtl),
            "the old first card moves away from the start edge",
        )
    }

    private companion object {
        const val SCREEN = "scroller"
        const val COUNT = 20
        val WINDOW_WIDTH = 400.dp
        val CARD_WIDTH = 100.dp
        val CARD_HEIGHT = 40.dp
        val GAP = 8.dp
    }
}
