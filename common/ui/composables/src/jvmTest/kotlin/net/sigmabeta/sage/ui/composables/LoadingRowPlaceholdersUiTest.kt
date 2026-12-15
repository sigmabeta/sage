package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.CtaListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LoadingRowPlaceholdersUiTest {
    private val rowPadding = PaddingValues(horizontal = 16.dp)

    private fun ComposeUiTest.renderPair(
        placeholder: ListModel,
        row: ListModel,
        style: SageRendererStyle = SageRendererStyle(),
    ) {
        setContent {
            MaterialTheme {
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                    renderers = SageRenderers(style = style),
                ) {
                    Box(Modifier.width(360.dp)) {
                        Column(Modifier.fillMaxWidth()) {
                            TaggedRow("placeholder", placeholder)
                            TaggedRow("row", row)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TaggedRow(tag: String, model: ListModel) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag)
        ) {
            model.Content(
                sink = ActionSink { },
                debug = false,
                mod = Modifier,
                pad = rowPadding,
            )
        }
    }

    private fun ComposeUiTest.heightPx(tag: String): Int =
        onNodeWithTag(tag).fetchSemanticsNode().size.height

    private fun ComposeUiTest.assertEqualHeights(label: String) {
        val placeholder = heightPx("placeholder")
        val row = heightPx("row")
        assertTrue(placeholder > 0, "$label placeholder has no height")
        assertEquals(row, placeholder, "$label placeholder ${placeholder}px vs row ${row}px")
    }

    private fun ctaPlaceholder() = LoadingItemListModel(
        loadingType = LoadingType.CTA,
        loadOperationName = "cta",
        loadPositionOffset = 0,
    )

    private fun ctaRow() = CtaListModel(
        icon = Icon.FavoriteEmpty,
        name = "Find a path to the future",
        clickAction = SageAction.Noop,
    )

    private fun labelValuePlaceholder() = LoadingItemListModel(
        loadingType = LoadingType.LABEL_VALUE,
        loadOperationName = "label_value",
        loadPositionOffset = 0,
    )

    private fun labelValueRow() = LabelValueListModel(
        label = "Days which are training days",
        value = "Every",
        clickAction = SageAction.Noop,
    )

    @Test
    fun `CTA placeholder matches ActionItem row height`() = runComposeUiTest {
        renderPair(ctaPlaceholder(), ctaRow())
        assertEqualHeights("CTA")
    }

    @Test
    fun `LABEL_VALUE placeholder matches LabelValueListItem row height`() = runComposeUiTest {
        renderPair(labelValuePlaceholder(), labelValueRow())
        assertEqualHeights("LABEL_VALUE")
    }

    @Test
    fun `CTA placeholder follows the row style`() = runComposeUiTest {
        renderPair(
            ctaPlaceholder(),
            ctaRow(),
            style = SageRendererStyle(rowTextVerticalPadding = 24.dp, actionIconVerticalPadding = 24.dp),
        )
        assertEqualHeights("CTA with row style")
    }

    @Test
    fun `LABEL_VALUE placeholder follows the row style`() = runComposeUiTest {
        renderPair(
            labelValuePlaceholder(),
            labelValueRow(),
            style = SageRendererStyle(rowTextVerticalPadding = 24.dp),
        )
        assertEqualHeights("LABEL_VALUE with row style")
    }
}
