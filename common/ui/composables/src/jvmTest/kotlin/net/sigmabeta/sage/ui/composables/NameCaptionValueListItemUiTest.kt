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
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.GridImageListModel
import net.sigmabeta.sage.components.IconNameCaptionListModel
import net.sigmabeta.sage.components.IconNameListModel
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.components.RowGlyph
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.ImageNameListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.components.NameCaptionValueListModel
import net.sigmabeta.sage.components.SingleTextListModel
import net.sigmabeta.sage.components.WideItemListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class NameCaptionValueListItemUiTest {
    private companion object {
        const val ROW_WIDTH_DP = 360f
        const val ROW_EDGE_DP = 16f
    }

    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private var models by mutableStateOf(emptyList<ListModel>())

    @Composable
    private fun TestTheme(content: @Composable () -> Unit) {
        MaterialTheme {
            ProvideSageRenderers(
                stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                content = content,
            )
        }
    }

    private fun ComposeUiTest.show(vararg initial: ListModel) {
        models = initial.toList()
        setContent {
            TestTheme {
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
                                sink = ActionSink { },
                                debug = false,
                                mod = Modifier,
                                pad = rowPadding,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.boundsOfText(text: String) =
        onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.rowBounds(rowId: Long) =
        onNodeWithTag("row-$rowId").fetchSemanticsNode().boundsInRoot

    @Test
    fun `long value caps at 45 percent of the row and keeps room for the name`() = runComposeUiTest {
        val longValue = "Succeeded (exit 0) · OVERALL: PASS · stopped after the time limit was reached"
        show(
            NameCaptionValueListModel(
                dataId = 1L,
                name = "A very long task name that must not be squeezed away",
                caption = "Gate · ticket · revision",
                value = longValue,
                clickAction = SageAction.Noop,
            ),
        )
        val pxPerDp = density.density
        val rowNode = onNodeWithTag("NameCaptionValueListModel").fetchSemanticsNode()
        val rowWidth = (ROW_WIDTH_DP - ROW_EDGE_DP) * pxPerDp
        val cap = rowWidth * 0.45f
        val value = boundsOfText(longValue)
        val name = boundsOfText("A very long task name that must not be squeezed away")

        assertEquals(cap, value.width, 1.5f, "value is capped at 45% of the row")
        assertTrue(
            name.width > (ROW_WIDTH_DP - ROW_EDGE_DP * 2) * pxPerDp * 0.45f,
            "name keeps the remaining width: ${name.width}px of ${rowNode.size.width}px",
        )
    }

    @Test
    fun `long value wraps to two end aligned lines and a short value stays on one centred line`() =
        runComposeUiTest {
            val longValue = "Succeeded (exit 0) · OVERALL: PASS · stopped after the time limit was reached"
            val shortValue = "2:18"
            show(
                NameCaptionValueListModel(1L, "Long", "caption", longValue, SageAction.Noop),
                NameCaptionValueListModel(2L, "Short", "caption", shortValue, SageAction.Noop),
            )
            val pxPerDp = density.density
            val rightEdge = (ROW_WIDTH_DP - ROW_EDGE_DP) * pxPerDp
            val longBounds = boundsOfText(longValue)
            val shortBounds = boundsOfText(shortValue)

            assertTrue(
                longBounds.height > shortBounds.height * 1.5f,
                "long value wraps: ${longBounds.height}px vs short ${shortBounds.height}px",
            )
            assertTrue(
                longBounds.height <= shortBounds.height * 2.5f,
                "long value stops at two lines: ${longBounds.height}px vs one line ${shortBounds.height}px",
            )
            assertEquals(rightEdge, longBounds.right, 1.5f, "wrapped value is end aligned")
            assertEquals(rightEdge, shortBounds.right, 1.5f, "short value is end aligned")
            assertTrue(
                shortBounds.width < rightEdge * 0.45f,
                "short value keeps its natural width: ${shortBounds.width}px",
            )
            val shortRow = rowBounds(2L)
            assertTrue(
                abs(shortBounds.center.y - shortRow.center.y) <= 1.5f,
                "short value is vertically centred: ${shortBounds.center.y} vs row ${shortRow.center.y}",
            )
        }

    private fun ListModel.withActive(active: Boolean): ListModel = when (this) {
        is SingleTextListModel -> copy(active = active)
        is LabelValueListModel -> copy(active = active)
        is NameCaptionListModel -> copy(active = active)
        is NameCaptionValueListModel -> copy(active = active)
        is IconNameListModel -> copy(active = active)
        is IconNameValueListModel -> copy(active = active)
        is IconNameCaptionListModel -> copy(active = active)
        is ImageNameListModel -> copy(active = active)
        is ImageNameCaptionListModel -> copy(active = active)
        is WideItemListModel -> copy(active = active)
        is GridImageListModel -> copy(active = active)
        else -> this
    }

    private fun activeRowModels(): List<ListModel> = textRowModels() + imageRowModels()

    private fun textRowModels(): List<ListModel> = listOf(
        SingleTextListModel(name = "single", clickAction = SageAction.Noop, active = true, dataId = 1L),
        LabelValueListModel(
            label = "label",
            value = "value",
            clickAction = SageAction.Noop,
            dataId = 2L,
            active = true,
        ),
        NameCaptionListModel(
            dataId = 3L,
            name = "name-caption",
            caption = "caption",
            clickAction = SageAction.Noop,
            active = true,
        ),
        NameCaptionValueListModel(4L, "name-caption-value", "caption", "value", SageAction.Noop, active = true),
        IconNameListModel(
            dataId = 5L,
            name = "icon-name",
            icon = Icon.Play,
            clickAction = SageAction.Noop,
            active = true,
        ),
        IconNameValueListModel(
            dataId = 11L,
            name = "icon-name-value",
            leading = RowGlyph.Registry(Icon.Play),
            active = true,
        ),
        IconNameCaptionListModel(
            dataId = 6L,
            name = "icon-name-caption",
            caption = "caption",
            icon = Icon.Play,
            clickAction = SageAction.Noop,
            active = true,
        ),
    )

    private fun imageRowModels(): List<ListModel> = listOf(
        ImageNameListModel(
            dataId = 7L,
            name = "image-name",
            sourceInfo = SourceInfo(null),
            imagePlaceholder = Icon.Album,
            clickAction = SageAction.Noop,
            active = true,
        ),
        ImageNameCaptionListModel(
            dataId = 8L,
            name = "image-name-caption",
            caption = "caption",
            sourceInfo = SourceInfo(null),
            imagePlaceholder = Icon.Album,
            clickAction = SageAction.Noop,
            active = true,
        ),
        WideItemListModel(
            dataId = 9L,
            name = "wide",
            sourceInfo = SourceInfo(null),
            imagePlaceholder = Icon.Album,
            clickAction = SageAction.Noop,
            active = true,
        ),
        GridImageListModel(
            dataId = 10L,
            name = "grid",
            sourceInfo = SourceInfo(null),
            imagePlaceholder = Icon.Album,
            clickAction = SageAction.Noop,
            active = true,
        ),
    )

    @Test
    fun `every built-in row model with an active state exposes selected semantics`() = runComposeUiTest {
        val tags = listOf(
            "SingleTextListModel",
            "LabelValueListModel",
            "NameCaptionListModel",
            "NameCaptionValueListModel",
            "IconNameListModel",
            "IconNameValueListModel",
            "IconNameCaptionListModel",
            "ImageNameListModel",
            "ImageNameCaptionListModel",
            "WideItemListModel",
            "GridImageListModel",
        )
        show(*activeRowModels().toTypedArray())
        tags.forEach { tag -> onNodeWithTag(tag).assertIsSelected() }

        models = activeRowModels().map { it.withActive(false) }
        waitForIdle()
        tags.forEach { tag -> onNodeWithTag(tag).assertIsNotSelected() }
    }

    @Test
    fun `active name caption value row is selected and inactive is not`() = runComposeUiTest {
        show(
            NameCaptionValueListModel(
                dataId = 1L,
                name = "Task",
                caption = "caption",
                value = "value",
                clickAction = SageAction.Noop,
                active = true,
            ),
        )
        onNodeWithTag("NameCaptionValueListModel").assertIsSelected()

        models = listOf(
            (models.single() as NameCaptionValueListModel).copy(active = false),
        )
        waitForIdle()
        onNodeWithTag("NameCaptionValueListModel").assertIsNotSelected()
    }
}
