package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.NameCaptionValueListModel
import net.sigmabeta.sage.components.RowGlyph
import net.sigmabeta.sage.components.StatusTone
import net.sigmabeta.sage.components.ValueIcon
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class IconNameValueCaptionRowUiTest {
    private companion object {
        const val ROW_WIDTH_DP = 360f
        const val ROW_EDGE_DP = 16f
        const val SCALE_NAME = "A very long task name that ends in an ellipsis before the value"
        const val SCALE_CAPTION = "Replaces a long caption that ends in an ellipsis near the value"
        const val SCALE_VALUE = "Complete · OVERALL: PASS · stopped after the time limit"
    }

    private data object OpenRow : SageAction()

    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()
    private var models by mutableStateOf(emptyList<ListModel>())

    @Composable
    private fun TestTheme(
        renderers: SageRenderers = SageRenderers(),
        fontScale: Float? = null,
        colorScheme: ColorScheme? = null,
        content: @Composable () -> Unit,
    ) {
        val density = LocalDensity.current
        val scaledDensity = if (fontScale == null) {
            density
        } else {
            Density(density.density, fontScale = fontScale)
        }
        CompositionLocalProvider(LocalDensity provides scaledDensity) {
            MaterialTheme(colorScheme = colorScheme ?: lightColorScheme()) {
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
        colorScheme: ColorScheme? = null,
    ) {
        models = initial.toList()
        setContent {
            TestTheme(renderers, fontScale, colorScheme) {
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

    private fun ComposeUiTest.showAgainstReference(
        iconRow: IconNameValueListModel,
        referenceRow: NameCaptionValueListModel,
    ) {
        setContent {
            TestTheme {
                Column(
                    modifier = Modifier
                        .width(ROW_WIDTH_DP.dp)
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    Box(Modifier.fillMaxWidth().testTag("icon-row")) {
                        iconRow.Content(ActionSink { }, false, Modifier, rowPadding)
                    }
                    Box(Modifier.fillMaxWidth().testTag("reference-row")) {
                        referenceRow.Content(ActionSink { }, false, Modifier, rowPadding)
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.assertBaselinesMatchReference(
        iconNameText: String,
        iconCaptionText: String,
        referenceNameText: String,
        referenceCaptionText: String,
    ) {
        val iconBounds = onNodeWithTag("icon-row").fetchSemanticsNode().boundsInRoot
        val referenceBounds = onNodeWithTag("reference-row").fetchSemanticsNode().boundsInRoot
        val iconName = boundsOfText(iconNameText)
        val iconCaption = boundsOfText(iconCaptionText)
        val referenceName = boundsOfText(referenceNameText)
        val referenceCaption = boundsOfText(referenceCaptionText)
        assertEquals(referenceBounds.height, iconBounds.height, 1.5f, "row height")
        assertEquals(
            referenceName.top - referenceBounds.top,
            iconName.top - iconBounds.top,
            1.5f,
            "name offset from row top",
        )
        assertEquals(
            referenceCaption.top - referenceBounds.top,
            iconCaption.top - iconBounds.top,
            1.5f,
            "caption offset from row top",
        )
        assertEquals(referenceName.height, iconName.height, 1.5f, "name text height")
        assertEquals(referenceCaption.height, iconCaption.height, 1.5f, "caption text height")
    }

    @Test
    fun `captioned row matches the name caption value row height and baselines`() = runComposeUiTest {
        val iconRow = IconNameValueListModel(
            dataId = 1L,
            name = "Build server",
            leading = RowGlyph.Registry(Icon.Computer),
            value = "Up to date",
            valueIcon = ValueIcon(Icon.Tag, StatusTone.POSITIVE, "Up to date"),
            caption = "Thu 17 Dec 2026",
        )
        val referenceRow = NameCaptionValueListModel(
            dataId = 2L,
            name = "Reference",
            caption = "Reference caption",
            value = "Done",
            clickAction = SageAction.Noop,
        )
        showAgainstReference(iconRow, referenceRow)
        assertBaselinesMatchReference("Build server", "Thu 17 Dec 2026", "Reference", "Reference caption")
        val pxPerDp = density.density
        val iconBounds = onNodeWithTag("icon-row").fetchSemanticsNode().boundsInRoot
        val iconName = boundsOfText("Build server")
        val iconCaption = boundsOfText("Thu 17 Dec 2026")
        val glyph = onNodeWithTag(ROW_GLYPH_REGISTRY_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(
            (ROW_EDGE_DP + 4f + 24f + 12f) * pxPerDp,
            iconName.left,
            1.5f,
            "name starts 12 dp after the glyph",
        )
        assertEquals(iconName.left, iconCaption.left, 1.5f, "name and caption share a left edge")
        assertEquals(
            glyph.boundsInRoot.right + 12f * pxPerDp,
            iconName.left,
            1.5f,
            "name starts 12 dp after the glyph",
        )
        assertTrue(iconBounds.height > 52f * pxPerDp, "captioned row is taller than the plain row")
    }

    @Test
    fun `long name caption and value stay on one line each with a capped value`() = runComposeUiTest {
        val longName = "A very long task name that ends in an ellipsis before the value and the caption"
        val longCaption = "Replaces a very long caption that also ends in an ellipsis near the value"
        val longValue = "Complete (exit 0) · OVERALL: PASS · stopped after the time limit was reached"
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = longName,
                leading = RowGlyph.Registry(Icon.Tag),
                value = longValue,
                valueIcon = ValueIcon(Icon.Warning, StatusTone.CAUTION, "Needs attention"),
                caption = longCaption,
            ),
            IconNameValueListModel(
                dataId = 2L,
                name = "S",
                leading = RowGlyph.Registry(Icon.Tag),
                value = "V",
                caption = "C",
            ),
        )
        val pxPerDp = density.density
        val maxValueWidth = (ROW_WIDTH_DP - ROW_EDGE_DP) * pxPerDp * 0.45f
        val value = boundsOfText(longValue)
        val name = boundsOfText(longName)
        val caption = boundsOfText(longCaption)
        val icon = onNodeWithContentDescription("Needs attention", useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot

        assertEquals(maxValueWidth, value.width, 1.5f, "value is capped at 45% of the row")
        assertEquals(boundsOfText("S").height, name.height, 1.5f, "long name stays on one line")
        assertEquals(boundsOfText("C").height, caption.height, 1.5f, "long caption stays on one line")
        assertTrue(name.right <= value.left, "name ends before the value starts")
        assertTrue(caption.right <= value.left, "caption ends before the value starts")
        assertEquals(8f * pxPerDp, icon.left - value.right, 1.5f, "gap before the value icon")
        assertEquals(
            (ROW_WIDTH_DP - ROW_EDGE_DP - 4f) * pxPerDp,
            icon.right,
            1.5f,
            "value icon sits before the 4 dp end inset",
        )
        val row = rowBounds(1L)
        val glyph = onAllNodesWithTag(ROW_GLYPH_REGISTRY_TAG, useUnmergedTree = true)
            .onFirst()
            .fetchSemanticsNode()
            .boundsInRoot
        assertTrue(abs(glyph.center.y - row.center.y) <= 1.5f, "glyph is vertically centred")
        assertTrue(abs(value.center.y - row.center.y) <= 1.5f, "value is vertically centred")
        assertTrue(abs(icon.center.y - row.center.y) <= 1.5f, "value icon is vertically centred")
    }

    private fun ComposeUiTest.greenDominantPixelsInText(tag: String, text: String): Int {
        val rowNode = onNodeWithTag(tag)
        val rowBounds = rowNode.fetchSemanticsNode().boundsInRoot
        val textBounds = boundsOfText(text)
        val pixels = rowNode.captureToImage().toPixelMap()
        val left = (textBounds.left - rowBounds.left).toInt().coerceIn(0, pixels.width - 1)
        val top = (textBounds.top - rowBounds.top).toInt().coerceIn(0, pixels.height - 1)
        val right = (textBounds.right - rowBounds.left).toInt().coerceIn(0, pixels.width - 1)
        val bottom = (textBounds.bottom - rowBounds.top).toInt().coerceIn(0, pixels.height - 1)
        var count = 0
        for (y in top..bottom) {
            for (x in left..right) {
                val pixel = pixels[x, y]
                if (pixel.green > pixel.red + 0.25f && pixel.green > pixel.blue + 0.25f) count++
            }
        }
        return count
    }

    @Test
    fun `active colours the caption primary like the name`() = runComposeUiTest {
        val scheme = lightColorScheme(
            primary = Color(0xFF00C000),
            onBackground = Color(0xFF111111),
            background = Color.White,
        )
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = "Active row",
                leading = RowGlyph.Registry(Icon.Tag),
                caption = "Active caption",
                active = true,
            ),
            IconNameValueListModel(
                dataId = 2L,
                name = "Inactive row",
                leading = RowGlyph.Registry(Icon.Tag),
                caption = "Inactive caption",
            ),
            colorScheme = scheme,
        )
        assertTrue(
            greenDominantPixelsInText("row-1", "Active caption") > 0,
            "active caption is painted primary",
        )
        assertTrue(
            greenDominantPixelsInText("row-1", "Active row") > 0,
            "active name is painted primary too",
        )
        assertEquals(
            0,
            greenDominantPixelsInText("row-2", "Inactive caption"),
            "inactive caption is not primary",
        )
    }

    @Test
    fun `captioned row merges name caption value and icon description in order`() = runComposeUiTest {
        show(
            IconNameValueListModel(
                dataId = 1L,
                name = "Release gate",
                leading = RowGlyph.Registry(Icon.Tag),
                value = "Passed",
                valueIcon = ValueIcon(Icon.Warning, StatusTone.POSITIVE, "Success"),
                caption = "Replaces Tue 15 Dec 2026",
            ),
        )
        val node = rowNode()
        assertEquals(listOf("Release gate", "Replaces Tue 15 Dec 2026", "Passed"), node.texts())
        assertEquals(listOf("Success"), node.descriptions())
    }

    @Test
    fun `a captioned row keeps the focus when its caption or value arrives`() = runComposeUiTest {
        val plain = IconNameValueListModel(
            dataId = 1L,
            name = "Build server",
            leading = RowGlyph.Registry(Icon.Computer),
            clickAction = OpenRow,
        )
        models = listOf(plain)
        setContent {
            val inputModes = LocalInputModeManager.current
            SideEffect { inputModes.requestInputMode(InputMode.Keyboard) }
            TestTheme { models.single().Content(ActionSink { }, false, Modifier, rowPadding) }
        }
        waitForIdle()
        onNodeWithTag("IconNameValueListModel").requestFocus().assertIsFocused()
        models = listOf(plain.copy(caption = "Replaces Tue 15 Dec 2026"))
        waitForIdle()
        onNodeWithTag("IconNameValueListModel").assertIsFocused()
        models = listOf(plain.copy(caption = "Replaces Tue 15 Dec 2026", value = "Ready"))
        waitForIdle()
        onNodeWithTag("IconNameValueListModel").assertIsFocused()
    }

    @Test
    fun `a captioned row without a value fits a parent asking for its intrinsic size`() = runComposeUiTest {
        val row = IconNameValueListModel(
            dataId = 1L,
            name = "Build server",
            leading = RowGlyph.Registry(Icon.Computer),
            caption = "Thu 17 Dec 2026",
            clickAction = OpenRow,
        )
        models = listOf(
            row,
            row.copy(
                caption = "Replaces One-off Build",
                valueIcon = ValueIcon(Icon.Tag, StatusTone.NEUTRAL, "Tag"),
            ),
        )
        setContent {
            TestTheme {
                Column(Modifier.width(IntrinsicSize.Max)) {
                    models.forEachIndexed { index, model ->
                        Box(Modifier.height(IntrinsicSize.Min).testTag("intrinsic-$index")) {
                            model.Content(ActionSink { }, false, Modifier, rowPadding)
                        }
                    }
                }
            }
        }
        val heights = models.indices.map {
            onNodeWithTag("intrinsic-$it").fetchSemanticsNode().boundsInRoot.height
        }
        heights.forEachIndexed { index, height ->
            assertEquals(heights.first(), height, 1.5f, "height of row $index")
            assertTrue(height > 52f * density.density, "captioned row keeps its caption height")
        }
        val name = onAllNodesWithText("Build server", useUnmergedTree = true).onFirst()
            .fetchSemanticsNode().boundsInRoot
        assertTrue(name.width > 0f, "the name has room")
    }

    private fun ComposeUiTest.renderCaptionedScale(fontScale: Float) {
        setContent {
            TestTheme(fontScale = fontScale) {
                Column(Modifier.width(ROW_WIDTH_DP.dp).background(MaterialTheme.colorScheme.background)) {
                    Box(Modifier.fillMaxWidth().testTag("row-1")) {
                        IconNameValueListModel(
                            dataId = 1L,
                            name = SCALE_NAME,
                            leading = RowGlyph.Registry(Icon.Tag),
                            value = SCALE_VALUE,
                            valueIcon = ValueIcon(Icon.Warning, StatusTone.CAUTION, "Needs attention"),
                            caption = SCALE_CAPTION,
                        ).Content(ActionSink { }, false, Modifier, rowPadding)
                    }
                    Box(Modifier.fillMaxWidth().testTag("row-2")) {
                        IconNameValueListModel(
                            dataId = 2L,
                            name = "N",
                            leading = RowGlyph.Registry(Icon.Tag),
                            value = "V",
                            caption = "C",
                        ).Content(ActionSink { }, false, Modifier, rowPadding)
                    }
                    Box(Modifier.fillMaxWidth().testTag("row-3")) {
                        NameCaptionValueListModel(
                            dataId = 3L,
                            name = "R",
                            caption = "RC",
                            value = "RV",
                            clickAction = SageAction.Noop,
                        ).Content(ActionSink { }, false, Modifier, rowPadding)
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.assertCaptionedScale(fontScale: Float) {
        renderCaptionedScale(fontScale)
        val pxPerDp = density.density
        val row = rowBounds(1L)
        val reference = rowBounds(3L)
        val name = boundsOfText(SCALE_NAME)
        val caption = boundsOfText(SCALE_CAPTION)
        val value = boundsOfText(SCALE_VALUE)
        val referenceName = boundsOfText("R")
        val referenceCaption = boundsOfText("RC")
        val icon = onNodeWithContentDescription("Needs attention", useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot
        val glyph = onAllNodesWithTag(ROW_GLYPH_REGISTRY_TAG, useUnmergedTree = true)
            .onFirst()
            .fetchSemanticsNode()
            .boundsInRoot
        val maxValueWidth = (ROW_WIDTH_DP - ROW_EDGE_DP) * pxPerDp * 0.45f

        assertEquals(reference.height, row.height, 1.5f, "row height at fontScale $fontScale")
        assertEquals(boundsOfText("N").height, name.height, 1.5f, "name is one line at $fontScale")
        assertEquals(boundsOfText("C").height, caption.height, 1.5f, "caption is one line at $fontScale")
        assertEquals(
            referenceName.top - reference.top,
            name.top - row.top,
            1.5f,
            "name baseline at $fontScale",
        )
        assertEquals(
            referenceCaption.top - reference.top,
            caption.top - row.top,
            1.5f,
            "caption baseline at $fontScale",
        )
        assertTrue(value.width <= maxValueWidth + 1.5f, "value keeps its cap at $fontScale")
        assertTrue(abs(glyph.center.y - row.center.y) <= 1.5f, "glyph centred at $fontScale")
        assertTrue(abs(value.center.y - row.center.y) <= 1.5f, "value centred at $fontScale")
        assertTrue(abs(icon.center.y - row.center.y) <= 1.5f, "value icon centred at $fontScale")
    }

    @Test
    fun `captioned row matches the name caption value row at 1_3 font scale`() {
        runComposeUiTest { assertCaptionedScale(1.3f) }
    }

    @Test
    fun `captioned row matches the name caption value row at 2_0 font scale`() {
        runComposeUiTest { assertCaptionedScale(2f) }
    }
}
