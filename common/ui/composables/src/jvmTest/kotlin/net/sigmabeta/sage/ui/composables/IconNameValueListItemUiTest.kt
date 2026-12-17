package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.RowGlyph
import net.sigmabeta.sage.components.StatusTone
import net.sigmabeta.sage.components.ValueIcon
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.vector
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class IconNameValueListItemUiTest {
    private companion object {
        const val ROW_WIDTH_DP = 360f
        const val ROW_EDGE_DP = 16f
    }

    private data object OpenRow : SageAction()

    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()
    private var models by mutableStateOf(emptyList<ListModel>())

    @Composable
    private fun TestTheme(
        renderers: SageRenderers = SageRenderers(),
        fontScale: Float? = null,
        content: @Composable () -> Unit,
    ) {
        val density = LocalDensity.current
        val scaledDensity = if (fontScale == null) {
            density
        } else {
            Density(density.density, fontScale = fontScale)
        }
        CompositionLocalProvider(LocalDensity provides scaledDensity) {
            MaterialTheme {
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                    renderers = renderers,
                    content = content,
                )
            }
        }
    }

    private fun ComposeUiTest.show(
        vararg initial: ListModel,
        renderers: SageRenderers = SageRenderers(),
        fontScale: Float? = null,
    ) {
        models = initial.toList()
        setContent {
            TestTheme(renderers, fontScale) {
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

    private fun ComposeUiTest.rowNode() =
        onNodeWithTag("IconNameValueListModel").fetchSemanticsNode()

    private fun SemanticsNode.texts(): List<String> = if (SemanticsProperties.Text in config) {
        config[SemanticsProperties.Text].map { it.text }
    } else {
        emptyList()
    }

    private fun SemanticsNode.descriptions(): List<String> =
        if (SemanticsProperties.ContentDescription in config) {
            config[SemanticsProperties.ContentDescription]
        } else {
            emptyList()
        }

    @Test
    fun `row is 52 dp tall and fills the list width`() = runComposeUiTest {
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = "Build server",
                leading = RowGlyph.Registry(Icon.Computer),
                clickAction = SageAction.Noop,
            ),
        )
        val pxPerDp = density.density
        val row = rowBounds(1L)
        assertEquals(52f * pxPerDp, row.height, 1.5f, "row height")
        assertEquals(ROW_WIDTH_DP * pxPerDp, row.width, 1.5f, "row fills the list width")
    }

    @Test
    fun `long name ends before the capped value and the value is end aligned`() = runComposeUiTest {
        val longName = "A very long task name that must end in an ellipsis before the value and its icon"
        val longValue = "Complete (exit 0) · OVERALL: PASS · stopped after the time limit was reached"
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = longName,
                leading = RowGlyph.Registry(Icon.Tag),
                value = longValue,
                valueIcon = ValueIcon(Icon.Warning, StatusTone.CAUTION, "Needs attention"),
            ),
        )
        val pxPerDp = density.density
        val rowWidth = (ROW_WIDTH_DP - ROW_EDGE_DP) * pxPerDp
        val maxValueWidth = rowWidth * 0.45f
        val valueBounds = boundsOfText(longValue)
        val nameBounds = boundsOfText(longName)
        val icon = onNodeWithContentDescription("Needs attention", useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot
        val row = rowNode()

        assertEquals(maxValueWidth, valueBounds.width, 1.5f, "value is capped at 45% of the row")
        assertTrue(
            nameBounds.width > 0f,
            "name keeps the remaining width: ${nameBounds.width}px of ${row.size.width}px",
        )
        assertTrue(
            nameBounds.right <= valueBounds.left,
            "name ends before the value starts: ${nameBounds.right} vs ${valueBounds.left}",
        )
        assertEquals(8f * pxPerDp, icon.left - valueBounds.right, 1.5f, "gap before the value icon")
        assertEquals(
            (ROW_WIDTH_DP - ROW_EDGE_DP - 4f) * pxPerDp,
            icon.right,
            1.5f,
            "value icon sits before the 4 dp end inset",
        )
    }

    @Test
    fun `value text sits 8 dp before the value icon and the icon is 24 dp`() = runComposeUiTest {
        val value = "Android 16"
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = "Build server",
                leading = RowGlyph.Registry(Icon.Computer),
                value = value,
                valueIcon = ValueIcon(Icon.Tag, StatusTone.POSITIVE, "Available"),
            ),
        )
        val pxPerDp = density.density
        val valueBounds = boundsOfText(value)
        val icon = onNodeWithContentDescription("Available", useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot
        assertEquals(24f * pxPerDp, icon.width, 1.5f, "value icon width")
        assertEquals(24f * pxPerDp, icon.height, 1.5f, "value icon height")
        assertEquals(8f * pxPerDp, icon.left - valueBounds.right, 1.5f, "gap before the value icon")
        assertEquals(
            (ROW_WIDTH_DP - ROW_EDGE_DP - 4f) * pxPerDp,
            icon.right,
            1.5f,
            "value icon sits before the 4 dp end inset",
        )
    }

    @Test
    fun `initial glyph is upper cased, decorative and absent from merged text`() = runComposeUiTest {
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = "Fetch the channel transcripts",
                leading = RowGlyph.Initial("f"),
                active = true,
            ),
        )
        val texts = rowNode().texts()
        assertEquals(listOf("Fetch the channel transcripts"), texts)
        assertTrue(texts.none { it == "F" }, "initial letter is decorative")
        onNodeWithTag(ICON_NAME_VALUE_INITIAL_GLYPH_TAG, useUnmergedTree = true).assertExists()
        onNodeWithTag("IconNameValueListModel").assertIsSelected()
    }

    @Test
    fun `unknown app glyph key falls back to initial from its first letter`() = runComposeUiTest {
        val requestedKeys = mutableListOf<String>()
        val renderers = SageRenderers(appGlyphFor = { key ->
            requestedKeys += key
            null
        })
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = "Assemble the debug build",
                leading = RowGlyph.App("vgLs"),
            ),
            renderers = renderers,
        )
        waitForIdle()
        assertEquals(setOf("vgLs"), requestedKeys.toSet())
        assertTrue(requestedKeys.isNotEmpty(), "appGlyphFor was not consulted")
        val texts = rowNode().texts()
        assertEquals(listOf("Assemble the debug build"), texts)
        onNodeWithTag(ICON_NAME_VALUE_INITIAL_GLYPH_TAG, useUnmergedTree = true).assertExists()
        onNodeWithTag(ICON_NAME_VALUE_APP_GLYPH_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `app glyph hook resolves keys to a vector`() = runComposeUiTest {
        val requestedKeys = mutableListOf<String>()
        val renderers = SageRenderers(appGlyphFor = { key ->
            requestedKeys += key
            if (key == "tag") Icon.Tag.vector() else null
        })
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = "Resolved",
                leading = RowGlyph.App("tag"),
            ),
            renderers = renderers,
        )
        waitForIdle()
        assertEquals(setOf("tag"), requestedKeys.toSet())
        assertTrue(requestedKeys.isNotEmpty(), "appGlyphFor was not consulted")
        val node = rowNode()
        assertEquals(listOf("Resolved"), node.texts())
        assertTrue(node.descriptions().isEmpty())
        val glyph = onNodeWithTag(ICON_NAME_VALUE_APP_GLYPH_TAG, useUnmergedTree = true)
        glyph.assertExists()
        val bounds = glyph.fetchSemanticsNode().boundsInRoot
        val pxPerDp = density.density
        assertEquals(24f * pxPerDp, bounds.width, 1.5f, "resolved app glyph width")
        assertEquals(24f * pxPerDp, bounds.height, 1.5f, "resolved app glyph height")
        onNodeWithTag(ICON_NAME_VALUE_INITIAL_GLYPH_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `row merges name, value text and value icon description into one node`() = runComposeUiTest {
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = "Release gate",
                leading = RowGlyph.Registry(Icon.Tag),
                value = "Passed",
                valueIcon = ValueIcon(Icon.Warning, StatusTone.POSITIVE, "Success"),
            ),
        )
        val node = rowNode()
        assertEquals(listOf("Release gate", "Passed"), node.texts())
        assertEquals(listOf("Success"), node.descriptions())
    }

    @Test
    fun `value icon requires a content description`() {
        assertFailsWith<IllegalArgumentException> {
            ValueIcon(Icon.Tag, StatusTone.NEUTRAL, " ")
        }
    }

    @Test
    fun `noop row is not clickable while a real action sends its click`() = runComposeUiTest {
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = "Header",
                leading = RowGlyph.Registry(Icon.Computer),
                clickAction = SageAction.Noop,
            ),
        )
        onNodeWithTag("IconNameValueListModel").assertHasNoClickAction()
        onNodeWithTag("IconNameValueListModel").performClick()
        assertTrue(sent.isEmpty())

        models = listOf(
            IconNameValueListModel(
                dataId = 1L,
                name = "Header",
                leading = RowGlyph.Registry(Icon.Computer),
                clickAction = OpenRow,
            ),
        )
        waitForIdle()
        onNodeWithTag("IconNameValueListModel").assertHasClickAction()
        onNodeWithTag("IconNameValueListModel").performClick()
        assertEquals(1, sent.size)
        assertEquals(OpenRow, sent.single())
    }

    @Test
    fun `active row exposes selected semantics and inactive does not`() = runComposeUiTest {
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = "Current",
                leading = RowGlyph.Registry(Icon.Tag),
                active = true,
            ),
        )
        onNodeWithTag("IconNameValueListModel").assertIsSelected()

        models = listOf(
            IconNameValueListModel(
                dataId = 1L,
                name = "Current",
                leading = RowGlyph.Registry(Icon.Tag),
                active = false,
            ),
        )
        waitForIdle()
        onNodeWithTag("IconNameValueListModel").assertIsNotSelected()
    }

    @Test
    fun `font scale grows the row while glyph and value icon stay 24 dp`() = runComposeUiTest {
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = "Run command",
                leading = RowGlyph.Registry(Icon.Tag),
                valueIcon = ValueIcon(Icon.Person, StatusTone.NEGATIVE, "Active"),
            ),
            fontScale = 1.3f,
        )
        val pxPerDp = density.density
        val row = rowBounds(1L)
        val icon = onNodeWithContentDescription("Active", useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot
        assertTrue(row.height > 52f * pxPerDp, "row grows with font scale: ${row.height}px")
        assertEquals(24f * pxPerDp, icon.width, 1.5f, "value icon stays 24 dp")
        assertEquals(24f * pxPerDp, icon.height, 1.5f, "value icon stays 24 dp")
        assertTrue(
            abs(row.center.y - icon.center.y) <= 1.5f,
            "value icon stays vertically centred",
        )
    }
}
