package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.NameCaptionCheckboxListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class NameCaptionCheckboxListItemUiTest {
    private val oneLine = "Send crash reports."
    private val twoLines = "Screens, setting names, device, errors and crashes; never titles, file names or paths."
    private val longCaption = "$twoLines Kept on for as long as the user leaves it on, and sent with each report."

    private fun ComposeUiTest.show(
        vararg captions: String,
        width: Dp = 360.dp,
        fontScale: Float = 1f,
    ) {
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MaterialTheme {
                    ProvideSageRenderers(
                        stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                    ) {
                        Column(Modifier.width(width)) {
                            captions.forEachIndexed { index, caption ->
                                Box(Modifier.fillMaxWidth().testTag("row-$index")) {
                                    row(index, caption).Content(
                                        sink = ActionSink { },
                                        debug = false,
                                        mod = Modifier,
                                        pad = PaddingValues(horizontal = 16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun row(index: Int, caption: String) = NameCaptionCheckboxListModel(
        settingId = "setting-$index",
        name = "Share usage data",
        caption = caption,
        checked = true,
        clickAction = SageAction.Noop,
    )

    private fun ComposeUiTest.captionBounds(caption: String): Rect =
        onNodeWithText(caption, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.rowBounds(index: Int): Rect =
        onNodeWithTag("row-$index").fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.textLayoutOf(text: String): TextLayoutResult {
        val node = onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        val action = checkNotNull(node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action) {
            "text node has no GetTextLayoutResult action"
        }
        assertTrue(action(results), "GetTextLayoutResult failed for $text")
        return results.single()
    }

    @Test
    fun `a long caption takes a second line and the row grows by that line`() = runComposeUiTest {
        show(oneLine, twoLines)
        val line = 16f * density.density
        assertEquals(line, captionBounds(oneLine).height, 1.5f, "one line")
        assertEquals(line * 2, captionBounds(twoLines).height, 1.5f, "two lines")
        assertEquals(rowBounds(0).height + line, rowBounds(1).height, 1.5f, "row height")
    }

    @Test
    fun `a long caption is laid out whole and the row grows to hold it`() =
        assertLongCaptionWhole(fontScale = 1f)

    @Test
    fun `a long caption at 200 percent font size is laid out whole`() =
        assertLongCaptionWhole(fontScale = 2f)

    private fun assertLongCaptionWhole(fontScale: Float) = runComposeUiTest {
        show(twoLines, longCaption, width = 384.dp, fontScale = fontScale)
        val layout = textLayoutOf(longCaption)
        val caption = captionBounds(longCaption)
        val row = rowBounds(1)
        assertTrue(layout.lineCount > 2, "long caption took ${layout.lineCount} lines at $fontScale")
        assertFalse(layout.hasVisualOverflow, "long caption is visually cut at $fontScale")
        assertTrue(caption.height > captionBounds(twoLines).height, "long caption is taller than two lines")
        assertTrue(caption.top >= row.top && caption.bottom <= row.bottom, "row holds the caption")
        assertTrue(row.height > rowBounds(0).height, "row grew past two lines")
    }
}
