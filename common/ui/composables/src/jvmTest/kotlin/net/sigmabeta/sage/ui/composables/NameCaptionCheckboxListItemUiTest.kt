package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.NameCaptionCheckboxListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class NameCaptionCheckboxListItemUiTest {
    private val oneLine = "Send crash reports."
    private val twoLines = "Screens, setting names, device, errors and crashes; never titles, file names or paths."
    private val manyLines = "$twoLines $twoLines $twoLines"

    private fun ComposeUiTest.show(vararg captions: String) {
        setContent {
            MaterialTheme {
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                ) {
                    Column(Modifier.width(360.dp)) {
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

    @Test
    fun `a long caption takes a second line and the row grows by that line`() = runComposeUiTest {
        show(oneLine, twoLines)
        val line = 16f * density.density
        assertEquals(line, captionBounds(oneLine).height, 1.5f, "one line")
        assertEquals(line * 2, captionBounds(twoLines).height, 1.5f, "two lines")
        assertEquals(rowBounds(0).height + line, rowBounds(1).height, 1.5f, "row height")
    }

    @Test
    fun `a caption stops at two lines`() = runComposeUiTest {
        show(twoLines, manyLines)
        assertEquals(captionBounds(twoLines).height, captionBounds(manyLines).height, 1.5f)
        assertEquals(rowBounds(0).height, rowBounds(1).height, 1.5f)
    }
}
