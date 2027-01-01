package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.IconNameCaptionListModel
import net.sigmabeta.sage.components.IconNameListModel
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.ImageNameListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.components.NameCaptionValueListModel
import net.sigmabeta.sage.components.RowGlyph
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.components.SearchResultListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A name row whose action is [SageAction.Noop] takes no input; any other action makes it one click target. */
@OptIn(ExperimentalTestApi::class)
class NoopRowsUiTest {
    private data object Open : SageAction()

    /** [selectable] is false for a row that has no active state and so reports none. */
    private class RowCase(
        val name: String,
        val texts: List<String> = listOf("Name", "Caption"),
        val selectable: Boolean = true,
        val model: (action: SageAction, active: Boolean) -> ListModel,
    )

    private val image = SourceInfo(null)

    private val textRows = listOf(
        RowCase("name, caption") { action, active ->
            NameCaptionListModel(1L, "Name", "Caption", action, active = active)
        },
        RowCase("name, caption, value", listOf("Name", "Caption", "Value")) { action, active ->
            NameCaptionValueListModel(1L, "Name", "Caption", "Value", action, active = active)
        },
        RowCase("icon, name", listOf("Name")) { action, active ->
            IconNameListModel(1L, "Name", Icon.Play, action, active = active)
        },
        RowCase("icon, name, value", listOf("Name", "Value")) { action, active ->
            IconNameValueListModel(1L, "Name", RowGlyph.Registry(Icon.Play), action, "Value", active = active)
        },
        RowCase("icon, name, caption") { action, active ->
            IconNameCaptionListModel(1L, "Name", "Caption", Icon.Play, action, active = active)
        },
    )

    private val imageRows = listOf(
        RowCase("image, name", listOf("Name")) { action, active ->
            ImageNameListModel(1L, "Name", image, Icon.Album, clickAction = action, active = active)
        },
        RowCase("round image, name, caption") { action, active ->
            imageNameCaption(action, active, RowImageShape.CIRCLE)
        },
        RowCase("page, name, caption") { action, active ->
            imageNameCaption(action, active, RowImageShape.PAGE)
        },
        RowCase("search result", selectable = false) { action, _ ->
            SearchResultListModel(1L, "Name", "Caption", image, Icon.Album, clickAction = action)
        },
    )

    private fun imageNameCaption(action: SageAction, active: Boolean, shape: RowImageShape) = ImageNameCaptionListModel(
        dataId = 1L,
        name = "Name",
        caption = "Caption",
        sourceInfo = image,
        imagePlaceholder = Icon.Album,
        clickAction = action,
        active = active,
        imageShape = shape,
    )

    private val sent = mutableListOf<SageAction>()

    /** Shows each row type in turn, in both active states, and hands [check] the row's one merged node. */
    private fun forEveryRow(
        action: SageAction,
        check: ComposeUiTest.(row: RowCase, active: Boolean, node: SemanticsConfiguration) -> Unit,
    ) = runComposeUiTest {
        var shown by mutableStateOf<ListModel?>(null)
        setContent {
            MaterialTheme {
                ProvideSageRenderers(MapStringProvider(SageComponentStrings.english) { it.toString() }) {
                    Box { shown?.Content({ sent += it }, false, Modifier, PaddingValues(horizontal = 16.dp)) }
                }
            }
        }
        (textRows + imageRows).forEach { row ->
            listOf(false, true).forEach { active ->
                val model = row.model(action, active)
                shown = model
                waitForIdle()
                sent.clear()
                check(row, active, rowNode(model).fetchSemanticsNode().config)
            }
        }
    }

    private fun ComposeUiTest.rowNode(model: ListModel) = onNodeWithTag(checkNotNull(model::class.simpleName))

    private fun assertReads(row: RowCase, active: Boolean, node: SemanticsConfiguration) {
        assertEquals(row.texts, node.getOrNull(SemanticsProperties.Text)?.map { it.text }, "${row.name}: texts")
        val selected = if (row.selectable) active else null
        assertEquals(selected, node.getOrNull(SemanticsProperties.Selected), "${row.name}: selected")
    }

    @Test
    fun `a row with no action takes no click and no focus`() {
        val clickable = mutableSetOf<String>()
        val focusable = mutableSetOf<String>()
        forEveryRow(SageAction.Noop) { row, active, node ->
            if (SemanticsActions.OnClick in node) clickable += row.name
            if (SemanticsProperties.Focused in node) focusable += row.name

            rowNode(row.model(SageAction.Noop, active)).performClick()
            if (sent.isNotEmpty()) clickable += row.name
        }
        assertEquals(emptySet(), clickable, "clickable rows")
        assertEquals(emptySet(), focusable, "rows that are focus stops")
    }

    @Test
    fun `a row with no action still reads as one node with its selected state`() =
        forEveryRow(SageAction.Noop) { row, active, node -> assertReads(row, active, node) }

    @Test
    fun `a row with an action is a focus stop and sends it once`() =
        forEveryRow(Open) { row, active, node ->
            assertTrue(SemanticsActions.OnClick in node, "${row.name}: not clickable")
            assertTrue(SemanticsProperties.Focused in node, "${row.name}: not a focus stop")
            assertReads(row, active, node)

            rowNode(row.model(Open, active)).performClick()
            assertEquals(listOf<SageAction>(Open), sent, row.name)
        }
}
