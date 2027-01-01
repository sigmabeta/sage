package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.IconNameCaptionListModel
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.NameCaptionCheckboxListModel
import net.sigmabeta.sage.components.NameCaptionValueListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class NameCaptionRowSpacingUiTest {
    private val rows = listOf<ListModel>(
        ImageNameCaptionListModel(
            dataId = 1L,
            name = "Round name",
            caption = "Round caption",
            sourceInfo = SourceInfo("probe"),
            imagePlaceholder = Icon.Album,
            clickAction = SageAction.Noop,
        ),
        IconNameCaptionListModel(
            dataId = 2L,
            name = "Icon name",
            caption = "Icon caption",
            icon = Icon.Album,
            clickAction = SageAction.Noop,
        ),
        NameCaptionCheckboxListModel(
            settingId = "checkbox",
            name = "Checkbox name",
            caption = "Checkbox caption",
            checked = true,
            clickAction = SageAction.Noop,
        ),
        NameCaptionValueListModel(
            dataId = 4L,
            name = "Value name",
            caption = "Value caption",
            value = "42",
            clickAction = SageAction.Noop,
        ),
    )

    private fun ComposeUiTest.show(fontScale: Float) {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                MaterialTheme {
                    ProvideSageRenderers(
                        stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                        renderers = SageRenderers(
                            imageContentFor = { { _, _, _, modifier -> Box(modifier.testTag("image")) } },
                        ),
                    ) {
                        Column(Modifier.width(360.dp)) {
                            rows.forEachIndexed { index, model ->
                                Box(Modifier.fillMaxWidth().testTag("row-$index")) {
                                    model.Content(ActionSink { }, false, Modifier, PaddingValues(horizontal = 16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.assertSameOffsets(fontScale: Float) {
        show(fontScale)
        val roundRow = onNodeWithTag("row-0").fetchSemanticsNode().boundsInRoot
        val iconRow = onNodeWithTag("row-1").fetchSemanticsNode().boundsInRoot
        val roundName = onNodeWithText("Round name", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val roundCaption = onNodeWithText("Round caption", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val iconName = onNodeWithText("Icon name", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val iconCaption = onNodeWithText("Icon caption", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

        fun assertNear(message: String, expected: Float, actual: Float) {
            assertTrue(
                abs(expected - actual) <= 1f,
                "$message: round $expected vs icon $actual at fontScale $fontScale",
            )
        }
        assertNear("name offset from row top", roundName.top - roundRow.top, iconName.top - iconRow.top)
        assertNear("caption offset from row top", roundCaption.top - roundRow.top, iconCaption.top - iconRow.top)
        assertNear("caption gap after name", roundCaption.top - roundName.top, iconCaption.top - iconName.top)
        assertNear(
            "name bottom to caption bottom",
            roundName.bottom - roundCaption.bottom,
            iconName.bottom - iconCaption.bottom,
        )
        assertNear(
            "caption offset from row bottom",
            roundRow.bottom - roundCaption.bottom,
            iconRow.bottom - iconCaption.bottom,
        )
        assertTrue(roundName.left == roundCaption.left, "round name and caption share a left edge")
        assertTrue(iconName.left == iconCaption.left, "icon name and caption share a left edge")

        val image = onNodeWithTag("image", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val textCentre = (roundName.top + roundCaption.bottom) / 2f
        val imageCentre = (image.top + image.bottom) / 2f
        val maxCentreOffset = 2f * fontScale
        assertTrue(
            abs(textCentre - imageCentre) <= maxCentreOffset,
            "text centre $textCentre is ${textCentre - imageCentre} dp from image centre $imageCentre " +
                "(limit $maxCentreOffset) at fontScale $fontScale",
        )
        val spaceAboveName = roundName.top - roundRow.top
        val iconSpaceAboveName = iconName.top - iconRow.top
        assertTrue(
            spaceAboveName >= 6f && iconSpaceAboveName >= 6f,
            "space above name round=$spaceAboveName icon=$iconSpaceAboveName at fontScale $fontScale",
        )
    }

    @Test
    fun `the round image row and the icon row place name and caption at the same offsets`() {
        runComposeUiTest { assertSameOffsets(1f) }
    }

    @Test
    fun `the rows keep the same name and caption offsets at larger font scales`() {
        listOf(1.3f, 2f).forEach { fontScale ->
            runComposeUiTest { assertSameOffsets(fontScale) }
        }
    }

    private fun ComposeUiTest.assertNameRoom(fontScale: Float) {
        show(fontScale)
        val checkboxRow = onNodeWithTag("row-2").fetchSemanticsNode().boundsInRoot
        val checkboxName = onNodeWithText("Checkbox name", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val valueRow = onNodeWithTag("row-3").fetchSemanticsNode().boundsInRoot
        val valueName = onNodeWithText("Value name", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val checkboxSpace = checkboxName.top - checkboxRow.top
        val valueSpace = valueName.top - valueRow.top
        assertTrue(
            checkboxSpace >= 6f,
            "space above checkbox name=$checkboxSpace at fontScale $fontScale",
        )
        assertTrue(
            valueSpace >= 6f,
            "space above value name=$valueSpace at fontScale $fontScale",
        )
    }

    @Test
    fun `the checkbox and value rows keep room above their names at every font scale`() {
        listOf(1f, 1.3f, 2f).forEach { fontScale ->
            runComposeUiTest { assertNameRoom(fontScale) }
        }
    }
}
