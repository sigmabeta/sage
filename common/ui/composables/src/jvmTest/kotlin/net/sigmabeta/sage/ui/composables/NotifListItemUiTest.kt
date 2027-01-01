package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.NotifListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class NotifListItemUiTest {
    private companion object {
        const val CONTAINER_WIDTH_DP = 500f
        const val CARD_MAX_WIDTH_DP = 340f
        const val CARD_HORIZONTAL_CONTENT_PADDING_DP = 24f
        const val TITLE_END_INSET_DP = 48f + 24f
        const val CARD_TOP_INSET_DP = 16f
        const val CARD_BOTTOM_INSET_DP = 24f
        const val CLEAR_BUTTON_SIZE_DP = 48f
        const val CARD_ROW_SPACING_DP = 16f
    }

    private val sent = mutableListOf<SageAction>()
    private var padding by mutableStateOf(PaddingValues())
    private var containerWidth by mutableStateOf(CONTAINER_WIDTH_DP.dp)
    private var dismissDescription by mutableStateOf<String?>(null)

    @Composable
    private fun TestContent(content: @Composable () -> Unit) {
        MaterialTheme {
            ProvideSageRenderers(
                stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                renderers = SageRenderers(),
                content = content,
            )
        }
    }

    private fun ComposeUiTest.show(
        padding: PaddingValues,
        containerWidth: Dp = CONTAINER_WIDTH_DP.dp,
        dismissDescription: String? = null,
        withAction: Boolean = true,
    ) {
        this@NotifListItemUiTest.padding = padding
        this@NotifListItemUiTest.containerWidth = containerWidth
        this@NotifListItemUiTest.dismissDescription = dismissDescription
        setContent {
            TestContent {
                Column(
                    modifier = Modifier
                        .width(this@NotifListItemUiTest.containerWidth)
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    val model = NotifListModel(
                        dataId = 1L,
                        title = "This App Is Cool",
                        description = "Here's what you need to know.",
                        actionLabel = "Find out more",
                        action = SageAction.Noop.takeIf { withAction },
                        isError = false,
                        dismissDescription = this@NotifListItemUiTest.dismissDescription,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("row-${model.dataId}"),
                    ) {
                        model.Content(
                            sink = ActionSink { sent += it },
                            debug = false,
                            mod = Modifier,
                            pad = this@NotifListItemUiTest.padding,
                        )
                    }
                }
            }
        }
    }

    /**
     * The card's visible left and right edges, derived from the title text: the card's content
     * column insets the title 24 dp from the card's left edge, and the title row leaves the
     * 48 dp clear button plus the same 24 dp inset on the right.
     */
    private fun ComposeUiTest.cardBounds(): FloatArray {
        val title = onNodeWithText("This App Is Cool", useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot
        val pxPerDp = density.density
        return floatArrayOf(
            title.left - CARD_HORIZONTAL_CONTENT_PADDING_DP * pxPerDp,
            title.right + TITLE_END_INSET_DP * pxPerDp,
        )
    }

    @Test
    fun `horizontal padding sits outside the card`() = runComposeUiTest {
        show(PaddingValues(horizontal = 16.dp))
        val pxPerDp = density.density
        val (left, right) = cardBounds()
        assertEquals(16f * pxPerDp, left, 1.5f, "card left edge")
        assertEquals(CARD_MAX_WIDTH_DP * pxPerDp, right - left, 1.5f, "card width")
    }

    @Test
    fun `empty padding leaves the card at the edge with the same width`() = runComposeUiTest {
        show(PaddingValues())
        val pxPerDp = density.density
        val (left, right) = cardBounds()
        assertEquals(0f, left, 1.5f, "card left edge")
        assertEquals(CARD_MAX_WIDTH_DP * pxPerDp, right - left, 1.5f, "card width")
    }

    @Test
    fun `narrow container keeps both side margins`() = runComposeUiTest {
        val containerWidth = 300.dp
        show(PaddingValues(horizontal = 16.dp), containerWidth = containerWidth)
        val pxPerDp = density.density
        val (left, right) = cardBounds()
        assertEquals(16f * pxPerDp, left, 1.5f, "left margin")
        assertEquals(
            (containerWidth.value - 16f) * pxPerDp,
            right,
            1.5f,
            "right margin",
        )
    }

    /**
     * Vertical edges of a card without an action, derived from its content: the title is centred
     * in the 48 dp clear button's row below the 16 dp top inset, and the description is the last
     * child, above the 24 dp bottom inset.
     */
    private fun ComposeUiTest.cardVerticalBounds(): Pair<Float, Float> {
        val pxPerDp = density.density
        val title = onNodeWithText("This App Is Cool", useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot
        val cardTop = (title.top + title.bottom) / 2f -
            (CARD_TOP_INSET_DP + CLEAR_BUTTON_SIZE_DP / 2f) * pxPerDp
        val descriptionBottom = onNodeWithText("Here's what you need to know.", useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot
            .bottom
        val cardBottom = descriptionBottom + CARD_BOTTOM_INSET_DP * pxPerDp
        return cardTop to cardBottom
    }

    private fun ComposeUiTest.assertCardVerticalSpacing(
        padding: PaddingValues,
        expectedTopDp: Float,
        expectedBottomDp: Float,
    ) {
        show(padding, withAction = false)
        val pxPerDp = density.density
        val row = onNodeWithTag("row-1").fetchSemanticsNode().boundsInRoot
        val (cardTop, cardBottom) = cardVerticalBounds()
        assertEquals(expectedTopDp * pxPerDp, cardTop - row.top, 1.5f, "space above the card")
        assertEquals(expectedBottomDp * pxPerDp, row.bottom - cardBottom, 1.5f, "space below the card")
    }

    @Test
    fun `the row leaves 16 dp above and below the card`() = runComposeUiTest {
        assertCardVerticalSpacing(
            padding = PaddingValues(),
            expectedTopDp = 16f,
            expectedBottomDp = 16f,
        )
    }

    @Test
    fun `caller padding sits outside the card spacing`() = runComposeUiTest {
        assertCardVerticalSpacing(
            padding = PaddingValues(top = 20.dp, bottom = 12.dp),
            expectedTopDp = 20f + 16f,
            expectedBottomDp = 12f + 16f,
        )
    }

    @Test
    fun `the dismiss description names the clear button and it sends NotifClearClicked`() =
        runComposeUiTest {
            show(PaddingValues(), dismissDescription = "Dismiss notice")

            onNodeWithContentDescription("Dismiss notice")
                .assertHasClickAction()
                .performClick()

            assertEquals<List<SageAction>>(listOf(SageAction.NotifClearClicked(1L)), sent)
        }
}
