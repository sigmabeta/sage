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
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.CtaListModel
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.components.RowGlyph
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.abs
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

    private fun captionedIconRow() = IconNameValueListModel(
        dataId = 1L,
        name = "Name",
        leading = RowGlyph.Registry(Icon.Computer),
        caption = "Caption",
        clickAction = SageAction.Noop,
    )

    private fun pillBands(pixels: PixelMap, x: Int): List<Pair<Int, Int>> {
        val bands = mutableListOf<Pair<Int, Int>>()
        var start = -1
        for (y in 0 until pixels.height) {
            val opaque = pixels[x, y].alpha > 0.9f
            if (opaque && start < 0) start = y
            if (!opaque && start >= 0) {
                bands += start to y - 1
                start = -1
            }
        }
        if (start >= 0) bands += start to pixels.height - 1
        return bands
    }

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
    fun `TEXT_CAPTION_IMAGE placeholder matches a captioned icon row height`() = runComposeUiTest {
        renderPair(imageCaptionPlaceholder(), captionedIconRow())
        assertEqualHeights("TEXT_CAPTION_IMAGE captioned icon row")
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
    fun `TEXT_CAPTION_IMAGE placeholder matches a captioned icon row at scaled densities`() {
        listOf(1.3f, 2f).forEach { scale ->
            runComposeUiTest {
                renderPair(imageCaptionPlaceholder(), captionedIconRow(), density = Density(2.625f, scale))
                assertEqualHeights("TEXT_CAPTION_IMAGE captioned icon scaled $scale")
            }
        }
    }

    @Test
    fun `TEXT_CAPTION_IMAGE pill centres match the loaded name and caption at every font scale`() {
        listOf(1f, 1.3f, 2f).forEach { scale ->
            runComposeUiTest {
                renderPair(imageCaptionPlaceholder(), imageCaptionRow(), density = Density(1f, scale))
                waitForIdle()
                val loadedRow = onNodeWithTag("row").fetchSemanticsNode().boundsInRoot
                val pixels = onNodeWithTag("placeholder").captureToImage().toPixelMap()
                val pills = pillBands(pixels, x = 100)
                assertEquals(2, pills.size, "expected two pills at fontScale $scale, got $pills")
                val name = onNodeWithText("Name", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val caption = onNodeWithText("Caption", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val nameCentre = (name.top + name.bottom) / 2f - loadedRow.top
                val captionCentre = (caption.top + caption.bottom) / 2f - loadedRow.top
                val namePillCentre = (pills[0].first + pills[0].second + 1) / 2f
                val captionPillCentre = (pills[1].first + pills[1].second + 1) / 2f
                assertTrue(
                    abs(namePillCentre - nameCentre) <= 1.5f,
                    "name pill centre $namePillCentre vs name centre $nameCentre at fontScale $scale",
                )
                assertTrue(
                    abs(captionPillCentre - captionCentre) <= 1.5f,
                    "caption pill centre $captionPillCentre vs caption centre $captionCentre " +
                        "at fontScale $scale",
                )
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
