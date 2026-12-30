package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.RowGlyph
import net.sigmabeta.sage.components.StatusCardListModel
import net.sigmabeta.sage.components.StatusTone
import net.sigmabeta.sage.components.ValueIcon
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.typography.sageTypography
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class StatusCardUiTest {
    private companion object {
        const val ROW_WIDTH_DP = 360f
    }

    private data object OpenCard : SageAction()

    private val sent = mutableListOf<SageAction>()
    private var models by mutableStateOf(emptyList<ListModel>())

    @Composable
    private fun TestTheme(
        fontScale: Float? = null,
        density: Density? = null,
        content: @Composable () -> Unit,
    ) {
        val current = LocalDensity.current
        val baseDensity = density ?: current
        val scaledDensity = if (fontScale == null) {
            baseDensity
        } else {
            Density(baseDensity.density, fontScale = fontScale)
        }
        CompositionLocalProvider(LocalDensity provides scaledDensity) {
            MaterialTheme(typography = sageTypography(FontFamily.Default, FontFamily.Default)) {
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                    content = content,
                )
            }
        }
    }

    private fun ComposeUiTest.show(
        vararg initial: ListModel,
        fontScale: Float? = null,
        padding: PaddingValues = PaddingValues(),
        density: Density? = null,
        referenceCaption: String? = null,
    ) {
        models = initial.toList()
        sent.clear()
        setContent {
            TestTheme(fontScale, density) {
                Column(
                    modifier = Modifier
                        .width(ROW_WIDTH_DP.dp)
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    models.forEach { model ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("row-${model.dataId}"),
                        ) {
                            model.Content(
                                sink = ActionSink { sent += it },
                                debug = false,
                                mod = Modifier,
                                pad = padding,
                            )
                        }
                    }
                    if (referenceCaption != null) {
                        Text(
                            text = referenceCaption,
                            style = MaterialTheme.typography.bodySmall.copy(
                                lineHeightStyle = StatusCardLineHeightStyle,
                            ),
                            modifier = Modifier.testTag("caption-reference"),
                        )
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.showScroller(vararg cards: ListModel, fontScale: Float? = null) {
        val scroller = HorizontalScrollerListModel(
            dataId = 100L,
            scrollingItems = cards.toList().toImmutableList(),
        )
        setContent {
            TestTheme(fontScale) {
                Box(modifier = Modifier.width(ROW_WIDTH_DP.dp).testTag("scroller")) {
                    scroller.Content(
                        sink = ActionSink { sent += it },
                        debug = false,
                        mod = Modifier,
                        pad = PaddingValues(),
                    )
                }
            }
        }
    }

    private fun ComposeUiTest.showInCell(model: ListModel, cellWidth: Dp) {
        setContent {
            TestTheme {
                Box(
                    modifier = Modifier.width(cellWidth).testTag("cell"),
                    propagateMinConstraints = true,
                ) {
                    model.Content(
                        sink = ActionSink { sent += it },
                        debug = false,
                        mod = Modifier,
                        pad = PaddingValues(),
                    )
                }
            }
        }
    }

    private fun ComposeUiTest.boundsOfText(text: String) =
        onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun textLayoutOf(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = checkNotNull(node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action) {
            "text node has no GetTextLayoutResult action"
        }
        assertTrue(action(results), "GetTextLayoutResult failed")
        return results.single()
    }

    private fun ComposeUiTest.rowBounds(rowId: Long) =
        onNodeWithTag("row-$rowId").fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.cardNodes() =
        onAllNodesWithTag("StatusCardListModel").fetchSemanticsNodes()

    private fun SemanticsNode.readingOrderText(): List<String> = buildList {
        config.getOrNull(SemanticsProperties.Text)?.forEach { add(it.text) }
        config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { add(it) }
        children.forEach { addAll(it.readingOrderText()) }
    }

    @Test
    fun `unmerged children read name caption and status in order with button role and click`() =
        runComposeUiTest {
            val name = "Reading lamp"
            val caption = "3 ready"
            val status = "Ready"
            show(
                StatusCardListModel(
                    dataId = 1L,
                    name = name,
                    leading = RowGlyph.Registry(Icon.Computer),
                    caption = caption,
                    statusIcon = ValueIcon(Icon.CheckCircleOutline, StatusTone.POSITIVE, status),
                    clickAction = OpenCard,
                ),
            )
            val node = onNodeWithTag("StatusCardListModel").fetchSemanticsNode()
            val texts = node.config[SemanticsProperties.Text].map { it.text }
            val descriptions = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

            assertEquals(listOf(name, caption), texts)
            assertEquals(listOf(status), descriptions)
            assertEquals(Role.Button, node.config.getOrNull(SemanticsProperties.Role))

            val unmergedRoot = onNodeWithTag("StatusCardListModel", useUnmergedTree = true)
                .fetchSemanticsNode()
            assertEquals(
                listOf(name, caption, status),
                unmergedRoot.readingOrderText(),
                "unmerged children are read name, caption, status",
            )
            val nameBounds = boundsOfText(name)
            val captionBounds = boundsOfText(caption)
            val statusBounds = onNodeWithContentDescription(status, useUnmergedTree = true)
                .fetchSemanticsNode()
                .boundsInRoot
            assertTrue(nameBounds.top < captionBounds.top, "name sits above the caption")
            assertTrue(nameBounds.bottom <= captionBounds.top + 1f, "name precedes the caption")
            assertTrue(nameBounds.right <= statusBounds.left + 0.5f, "name sits before the status icon")
            assertTrue(captionBounds.right <= statusBounds.left + 0.5f, "caption sits before the status icon")

            onNodeWithTag("StatusCardListModel").performClick()
            assertEquals(listOf<SageAction>(OpenCard), sent)
        }

    @Test
    fun `button role and click exist only when clickable`() = runComposeUiTest {
        show(
            StatusCardListModel(
                dataId = 1L,
                name = "Reading lamp",
                leading = RowGlyph.Registry(Icon.Computer),
                clickAction = SageAction.Noop,
            ),
        )
        val noopNode = onNodeWithTag("StatusCardListModel").fetchSemanticsNode()
        assertNull(noopNode.config.getOrNull(SemanticsProperties.Role))
        onNodeWithTag("StatusCardListModel").assertHasNoClickAction()
        onNodeWithTag("StatusCardListModel").performClick()
        assertTrue(sent.isEmpty(), "Noop card sent $sent")

        models = listOf(
            StatusCardListModel(
                dataId = 1L,
                name = "Reading lamp",
                leading = RowGlyph.Registry(Icon.Computer),
                clickAction = OpenCard,
            ),
        )
        waitForIdle()
        val clickableNode = onNodeWithTag("StatusCardListModel").fetchSemanticsNode()
        assertEquals(Role.Button, clickableNode.config.getOrNull(SemanticsProperties.Role))
        onNodeWithTag("StatusCardListModel").assertHasClickAction()
        onNodeWithTag("StatusCardListModel").performClick()
        assertEquals(listOf<SageAction>(OpenCard), sent)
    }

    @Test
    fun `Enter activates the card`() = runComposeUiTest {
        show(
            StatusCardListModel(
                dataId = 1L,
                name = "Reading lamp",
                leading = RowGlyph.Registry(Icon.Computer),
                clickAction = OpenCard,
            ),
        )
        onNodeWithTag("StatusCardListModel").requestFocus()
        waitForIdle()
        onRoot().performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(listOf<SageAction>(OpenCard), sent)
    }

    @Test
    fun `caption equal to the status description is spoken once`() = runComposeUiTest {
        val caption = "Paused"
        show(
            StatusCardListModel(
                dataId = 1L,
                name = "Desk lamp",
                leading = RowGlyph.Registry(Icon.Computer),
                caption = caption,
                statusIcon = ValueIcon(Icon.Pause, StatusTone.MUTED, caption),
            ),
        )
        val node = onNodeWithTag("StatusCardListModel").fetchSemanticsNode()
        val texts = node.config[SemanticsProperties.Text].map { it.text }
        val descriptions = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

        assertEquals(listOf("Desk lamp", caption), texts)
        assertTrue(descriptions.isEmpty(), "status description repeated caption: $descriptions")
        assertEquals(1, texts.count { it == caption }, "caption appears once")
    }

    private fun ComposeUiTest.assertCardHeights(fontScale: Float, expectedRowHeightDp: Float) {
        show(
            StatusCardListModel(
                dataId = 1L,
                name = "Reading lamp",
                leading = RowGlyph.Registry(Icon.Computer),
                caption = "3 ready",
            ),
            StatusCardListModel(
                dataId = 2L,
                name = "DEMO-57: Rebuild the search index",
                leading = RowGlyph.Registry(Icon.Tag),
                caption = "studio-printer/tray-2",
            ),
            StatusCardListModel(
                dataId = 3L,
                name = "Desk lamp",
                leading = RowGlyph.Registry(Icon.Computer),
            ),
            fontScale = fontScale,
        )
        val oneLine = rowBounds(1L)
        val twoLine = rowBounds(2L)
        val noCaption = rowBounds(3L)
        val px = density.density

        assertEquals(oneLine.height, twoLine.height, 0.5f, "one-line vs two-line at scale $fontScale")
        assertEquals(oneLine.height, noCaption.height, 0.5f, "one-line vs no-caption at scale $fontScale")
        assertEquals(
            expectedRowHeightDp * px,
            oneLine.height,
            2f * px,
            "card row height at scale $fontScale",
        )
    }

    @Test
    fun `cards of one-line two-line and no-caption content share the same height`() {
        runComposeUiTest { assertCardHeights(fontScale = 1f, expectedRowHeightDp = 80f) }
        runComposeUiTest { assertCardHeights(fontScale = 2f, expectedRowHeightDp = 136f) }
    }

    @Test
    fun `two-line card with caption takes full height under sage typography at every scale`() {
        val name = "DEMO-57: Rebuild the search index"
        val caption = "3 ready"
        listOf(1f to 72f, 1.5f to 100f, 2f to 128f).forEach { (scale, cardHeightDp) ->
            runComposeUiTest {
                show(
                    StatusCardListModel(
                        dataId = 1L,
                        name = name,
                        leading = RowGlyph.Registry(Icon.Tag),
                        caption = caption,
                        statusIcon = ValueIcon(Icon.CheckCircleOutline, StatusTone.POSITIVE, "Ready"),
                    ),
                    fontScale = scale,
                )
                val px = density.density
                val row = rowBounds(1L)
                val nameBounds = boundsOfText(name)
                val captionBounds = boundsOfText(caption)

                assertEquals(
                    (cardHeightDp + 8f) * px,
                    row.height,
                    2f * px,
                    "card row height at scale $scale",
                )
                assertEquals(
                    2f * 20f * scale * px,
                    nameBounds.height,
                    2f * px,
                    "two-line name takes two full lines at scale $scale",
                )
                assertEquals(
                    16f * scale * px,
                    captionBounds.height,
                    2f * px,
                    "caption keeps its full line height at scale $scale",
                )
                assertTrue(
                    captionBounds.top >= row.top + 12f * px - 2f * px,
                    "caption starts inside the card at scale $scale: ${captionBounds.top - row.top}",
                )
                assertTrue(
                    captionBounds.bottom <= row.bottom - 12f * px + 2f * px,
                    "caption stays inside the card at scale $scale: ${row.bottom - captionBounds.bottom}",
                )
            }
        }
    }

    @Test
    fun `two-line card keeps full caption layout inside its padding at fractional density`() =
        runComposeUiTest {
            val name = "DEMO-57: Rebuild the search index"
            val caption = "3 ready"
            show(
                StatusCardListModel(
                    dataId = 1L,
                    name = name,
                    leading = RowGlyph.Registry(Icon.Tag),
                    caption = caption,
                ),
                density = Density(2.625f, 1f),
                referenceCaption = caption,
            )
            val card = cardNodes().single().boundsInRoot
            val captionNode = onNode(
                hasText(caption) and hasAnyAncestor(hasTestTag("row-1")),
                useUnmergedTree = true,
            ).fetchSemanticsNode()
            val captionLayout = textLayoutOf(captionNode)
            val referenceLayout = textLayoutOf(
                onNodeWithTag("caption-reference").fetchSemanticsNode(),
            )
            val px = density.density
            val verticalInset = 8f * px
            val horizontalInset = 12f * px

            assertEquals(
                referenceLayout.size.height.toFloat(),
                captionLayout.size.height.toFloat(),
                0.5f,
                "caption keeps its unconstrained one-line layout height",
            )
            val bounds = captionNode.boundsInRoot
            assertTrue(
                bounds.top >= card.top + verticalInset - 0.5f,
                "caption top ${bounds.top} inside padded area ${card.top + verticalInset}",
            )
            assertTrue(
                bounds.bottom <= card.bottom - verticalInset + 0.5f,
                "caption bottom ${bounds.bottom} inside padded area ${card.bottom - verticalInset}",
            )
            assertTrue(
                bounds.left >= card.left + horizontalInset - 0.5f,
                "caption left ${bounds.left} inside padded area ${card.left + horizontalInset}",
            )
            assertTrue(
                bounds.right <= card.right - horizontalInset + 0.5f,
                "caption right ${bounds.right} inside padded area ${card.right - horizontalInset}",
            )
        }

    @Test
    fun `card width is 240 dp at scale 1 and capped at 320 dp at scale 2 inside a horizontal scroller`() {
        runComposeUiTest {
            showScroller(
                StatusCardListModel(
                    dataId = 1L,
                    name = "Reading lamp",
                    leading = RowGlyph.Registry(Icon.Computer),
                    caption = "3 ready",
                ),
                fontScale = 1f,
            )
            val width = cardNodes().single().boundsInRoot.width
            assertEquals(240f * density.density, width, 1.5f, "width at scale 1")
        }
        runComposeUiTest {
            showScroller(
                StatusCardListModel(
                    dataId = 1L,
                    name = "Reading lamp",
                    leading = RowGlyph.Registry(Icon.Computer),
                    caption = "3 ready",
                ),
                fontScale = 1.2f,
            )
            val width = cardNodes().single().boundsInRoot.width
            assertEquals(288f * density.density, width, 1.5f, "width at scale 1.2")
        }
        runComposeUiTest {
            showScroller(
                StatusCardListModel(
                    dataId = 1L,
                    name = "Reading lamp",
                    leading = RowGlyph.Registry(Icon.Computer),
                    caption = "3 ready",
                ),
                fontScale = 2f,
            )
            val width = cardNodes().single().boundsInRoot.width
            assertEquals(320f * density.density, width, 1.5f, "width at scale 2")
        }
    }

    @Test
    fun `a constrained cell width wins over the card width`() {
        listOf(180.dp, 300.dp).forEach { cellWidth ->
            runComposeUiTest {
                showInCell(
                    StatusCardListModel(
                        dataId = 1L,
                        name = "Reading lamp",
                        leading = RowGlyph.Registry(Icon.Computer),
                        caption = "3 ready",
                    ),
                    cellWidth,
                )
                val card = cardNodes().single().boundsInRoot
                assertEquals(
                    cellWidth.value * density.density,
                    card.width,
                    1.5f,
                    "card width in a $cellWidth cell",
                )
            }
        }
    }

    @Test
    fun `no status icon leaves its space to the text`() = runComposeUiTest {
        val name = "studio-printer/tray-2/loading-paper"
        show(
            StatusCardListModel(
                dataId = 1L,
                name = name,
                leading = RowGlyph.Registry(Icon.Computer),
            ),
            StatusCardListModel(
                dataId = 2L,
                name = name,
                leading = RowGlyph.Registry(Icon.Computer),
                statusIcon = ValueIcon(Icon.CheckCircleOutline, StatusTone.POSITIVE, "Ready"),
            ),
        )
        val px = density.density
        val textBounds = onAllNodesWithText(name, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.boundsInRoot }
            .sortedBy { it.top }
        val cards = cardNodes().map { it.boundsInRoot }.sortedBy { it.top }
        assertEquals(2, textBounds.size)
        assertEquals(2, cards.size)
        val noIconText = textBounds[0]
        val withIconText = textBounds[1]

        assertTrue(
            noIconText.width > withIconText.width,
            "no-icon text ${noIconText.width}px vs with-icon ${withIconText.width}px",
        )
        assertEquals(
            32f * px,
            noIconText.width - withIconText.width,
            2f * px,
            "freed icon space returned to text",
        )
        assertEquals(
            cards[0].right - 12f * px,
            noIconText.right,
            1.5f,
            "no-icon text reaches the card's end padding",
        )
    }
}
