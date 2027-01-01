package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.CtaListModel
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.images.SourceInfo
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
        density: Density? = null,
        typography: Typography? = null,
    ) {
        setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides (density ?: currentDensity)) {
                if (typography == null) {
                    MaterialTheme {
                        PairContent(placeholder, row)
                    }
                } else {
                    MaterialTheme(typography = typography) {
                        PairContent(placeholder, row)
                    }
                }
            }
        }
    }

    @Composable
    private fun PairContent(placeholder: ListModel, row: ListModel) {
        ProvideSageRenderers(
            stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
        ) {
            Box(Modifier.width(360.dp)) {
                Column(Modifier.fillMaxWidth()) {
                    TaggedRow("placeholder", placeholder)
                    TaggedRow("row", row)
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

    private fun imageCaptionPlaceholder() = LoadingItemListModel(
        loadingType = LoadingType.TEXT_CAPTION_IMAGE,
        loadOperationName = "image_caption",
        loadPositionOffset = 0,
    )

    private fun imageCaptionRow() = ImageNameCaptionListModel(
        dataId = 1L,
        name = "Name",
        caption = "Caption",
        sourceInfo = SourceInfo("placeholder"),
        imagePlaceholder = Icon.Album,
        clickAction = SageAction.Noop,
    )

    private fun unspecifiedLineHeightTypography(): Typography {
        val base = Typography()
        return Typography(
            titleMedium = base.titleMedium.copy(lineHeight = TextUnit.Unspecified),
            labelLarge = base.labelLarge.copy(lineHeight = TextUnit.Unspecified),
        )
    }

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
    fun `TEXT_CAPTION_IMAGE placeholder matches ImageNameCaptionListItem row height`() = runComposeUiTest {
        renderPair(imageCaptionPlaceholder(), imageCaptionRow())
        assertEqualHeights("TEXT_CAPTION_IMAGE")
    }

    @Test
    fun `TEXT_CAPTION_IMAGE placeholder matches row height at scaled densities`() {
        listOf(1.3f, 2f).forEach { scale ->
            runComposeUiTest {
                renderPair(imageCaptionPlaceholder(), imageCaptionRow(), density = Density(2.625f, scale))
                assertEqualHeights("TEXT_CAPTION_IMAGE scaled $scale")
            }
        }
    }

    @Test
    fun `CTA placeholder matches ActionItem row height at scaled density`() = runComposeUiTest {
        renderPair(ctaPlaceholder(), ctaRow(), density = Density(2.625f, fontScale = 1.3f))
        assertEqualHeights("CTA scaled")
    }

    @Test
    fun `LABEL_VALUE placeholder matches LabelValueListItem row height at scaled density`() = runComposeUiTest {
        renderPair(labelValuePlaceholder(), labelValueRow(), density = Density(2.625f, fontScale = 1.3f))
        assertEqualHeights("LABEL_VALUE scaled")
    }

    @Test
    fun `CTA placeholder matches ActionItem row height with unspecified line height`() = runComposeUiTest {
        renderPair(ctaPlaceholder(), ctaRow(), typography = unspecifiedLineHeightTypography())
        assertEqualHeights("CTA unspecified line height")
    }

    @Test
    fun `LABEL_VALUE placeholder matches LabelValueListItem row height with unspecified line height`() =
        runComposeUiTest {
            renderPair(labelValuePlaceholder(), labelValueRow(), typography = unspecifiedLineHeightTypography())
            assertEqualHeights("LABEL_VALUE unspecified line height")
        }
}
