package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ListItemDebugOverlayUiTest {
    private companion object {
        const val ROW_WIDTH_DP = 360f
        const val FILL_ALPHA = 0.25f
        const val COLOR_TOLERANCE = 4

        val BUILT_IN_NAMES = setOf(
            "ActionItem",
            "ButtonListItem",
            "CodeBlockListItem",
            "CollapsibleDetailsListItem",
            "ConfirmationListItem",
            "DraggableListItem",
            "EditTextListItem",
            "EmptyListIndicator",
            "ExpandingDropdownListItem",
            "FormMessageListItem",
            "GridImage",
            "HeroImage",
            "HorizontalScroller",
            "IconNameCaptionListItem",
            "IconNameListItem",
            "IconNameValueListItem",
            "ImageNameCaptionListItem",
            "ImageNameListItem",
            "LabelCheckboxItem",
            "LabelNoThingyItem",
            "LabelRatingListItem",
            "LabelValueListItem",
            "LevelBarListItem",
            "LoadingCtaItem",
            "LoadingItem",
            "LoadingLabelValueItem",
            "LoadingSectionHeader",
            "LoadingTextItem",
            "NameCaptionCheckboxListItem",
            "NameCaptionListItem",
            "NameCaptionValueActionListItem",
            "NameCaptionValueListItem",
            "NotifListItem",
            "SearchHistoryListItem",
            "SectionHeader",
            "SectionListItem",
            "SliderListItem",
            "SmallText",
            "StepperListItem",
            "Subsection",
            "SubsectionHeader",
            "TextFieldListItem",
            "WideItem",
        )
    }

    private class CustomRowModel(override val dataId: Long = 3L) : ListModel() {
        override val columns = COLUMNS_ALL
    }

    private data class CapturedRow(
        val pixels: PixelMap,
        val density: Float,
    )

    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()
    private var models by mutableStateOf(emptyList<ListModel>())

    private fun labelValueModel() = LabelValueListModel(
        dataId = 1L,
        label = "Label",
        value = "Value",
        clickAction = SageAction.Noop,
    )

    private fun imageNameCaptionModel() = ImageNameCaptionListModel(
        dataId = 2L,
        name = "Name",
        caption = "Caption",
        sourceInfo = SourceInfo(null),
        imagePlaceholder = Icon.Album,
        clickAction = SageAction.Noop,
    )

    @Composable
    private fun TestTheme(
        renderers: SageRenderers = SageRenderers(),
        content: @Composable () -> Unit,
    ) {
        MaterialTheme {
            ProvideSageRenderers(
                stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                renderers = renderers,
                content = content,
            )
        }
    }

    private fun ComposeUiTest.show(
        vararg initial: ListModel,
        renderers: SageRenderers = SageRenderers(),
    ) {
        models = initial.toList()
        setContent {
            TestTheme(renderers) {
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

    private fun captureRow(model: ListModel, renderers: SageRenderers): CapturedRow {
        var captured: CapturedRow? = null
        runComposeUiTest {
            show(model, renderers = renderers)
            waitForIdle()
            val pixels = onNodeWithTag("row-${model.dataId}").captureToImage().toPixelMap()
            captured = CapturedRow(pixels, density.density)
        }
        return checkNotNull(captured)
    }

    /** Renders [LabelValueListItem] directly, without the overlay, as the pixel baseline. */
    private fun captureDirectLabelValueRow(renderers: SageRenderers): CapturedRow {
        var captured: CapturedRow? = null
        runComposeUiTest {
            val model = labelValueModel()
            setContent {
                TestTheme(renderers) {
                    Column(
                        modifier = Modifier
                            .width(ROW_WIDTH_DP.dp)
                            .background(MaterialTheme.colorScheme.background),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("baseline"),
                        ) {
                            LabelValueListItem(
                                model = model,
                                actionSink = ActionSink { },
                                modifier = Modifier,
                                padding = rowPadding,
                            )
                        }
                    }
                }
            }
            waitForIdle()
            val pixels = onNodeWithTag("baseline").captureToImage().toPixelMap()
            captured = CapturedRow(pixels, density.density)
        }
        return checkNotNull(captured)
    }

    private fun assertPixelsEqual(expected: PixelMap, actual: PixelMap) {
        assertEquals(expected.width, actual.width, "width")
        assertEquals(expected.height, actual.height, "height")
        for (y in 0 until expected.height) {
            for (x in 0 until expected.width) {
                assertEquals(expected[x, y], actual[x, y], "pixel ($x, $y)")
            }
        }
    }

    private fun channelsNearlyEqual(expected: Color, actual: Color, tolerance: Int): Boolean {
        val expectedArgb = expected.toArgb()
        val actualArgb = actual.toArgb()
        fun channel(argb: Int, shift: Int) = (argb shr shift) and 0xFF
        return abs(channel(expectedArgb, 16) - channel(actualArgb, 16)) <= tolerance &&
            abs(channel(expectedArgb, 8) - channel(actualArgb, 8)) <= tolerance &&
            abs(channel(expectedArgb, 0) - channel(actualArgb, 0)) <= tolerance &&
            abs(channel(expectedArgb, 24) - channel(actualArgb, 24)) <= tolerance
    }

    private fun assertColorNear(expected: Color, actual: Color, tolerance: Int, message: String) {
        assertTrue(
            channelsNearlyEqual(expected, actual, tolerance),
            "$message: expected $expected, got $actual",
        )
    }

    private fun tinted(background: Color, overlay: Color, alpha: Float): Color = Color(
        red = background.red * (1f - alpha) + overlay.red * alpha,
        green = background.green * (1f - alpha) + overlay.green * alpha,
        blue = background.blue * (1f - alpha) + overlay.blue * alpha,
        alpha = background.alpha,
    )

    private fun borderInset(captured: CapturedRow): Int {
        val strokePx = 2f * captured.density
        return (strokePx / 2f).roundToInt().coerceAtLeast(0)
    }

    private fun assertBorderColor(captured: CapturedRow, color: Color) {
        val pixels = captured.pixels
        val inset = borderInset(captured)
        val topEdge = pixels[pixels.width / 2, inset.coerceAtMost(pixels.height - 1)]
        assertColorNear(color, topEdge, COLOR_TOLERANCE, "top border")
        val leftEdge = pixels[inset.coerceAtMost(pixels.width - 1), pixels.height / 2]
        assertColorNear(color, leftEdge, COLOR_TOLERANCE, "left border")
    }

    private fun assertNoBorder(captured: CapturedRow, color: Color) {
        val pixels = captured.pixels
        val inset = borderInset(captured)
        val topEdge = pixels[pixels.width / 2, inset.coerceAtMost(pixels.height - 1)]
        assertTrue(
            !channelsNearlyEqual(color, topEdge, COLOR_TOLERANCE),
            "expected no border, got overlay colour $topEdge",
        )
    }

    private fun countGreyLabelPixels(captured: CapturedRow): Int {
        val pixels = captured.pixels
        val band = (14f * captured.density).roundToInt().coerceAtMost(pixels.height)
        val halfWidth = (pixels.width * 0.4f).roundToInt()
        val xStart = (pixels.width / 2 - halfWidth).coerceAtLeast(0)
        val xEnd = (pixels.width / 2 + halfWidth).coerceAtMost(pixels.width)
        val yStart = (pixels.height - band).coerceAtLeast(0)
        val grey = Color.Gray
        var count = 0
        for (y in yStart until pixels.height) {
            for (x in xStart until xEnd) {
                if (channelsNearlyEqual(grey, pixels[x, y], 8)) count++
            }
        }
        return count
    }

    @Test
    fun `default renderers render no overlay across the row bounds`() {
        val captured = captureRow(labelValueModel(), SageRenderers())
        val baseline = captureDirectLabelValueRow(SageRenderers())
        assertPixelsEqual(baseline.pixels, captured.pixels)
        assertNoBorder(captured, listItemDebugOverlayColor("LabelValueListItem"))
    }

    @Test
    fun `enabled switch draws border tint and class name label`() {
        val model = labelValueModel()
        val off = captureRow(model, SageRenderers())
        val on = captureRow(model, SageRenderers(showListItemDebugOverlay = true))

        // The draw-only overlay leaves the layout size untouched.
        assertEquals(off.pixels.width, on.pixels.width, "width")
        assertEquals(off.pixels.height, on.pixels.height, "height")

        val color = listItemDebugOverlayColor("LabelValueListItem")
        assertBorderColor(on, color)

        val strokePx = 2f * on.density
        val clearX = (strokePx + 4f * on.density).roundToInt()
            .coerceAtMost(on.pixels.width - 1)
        val clearY = on.pixels.height / 2
        val offPixel = off.pixels[clearX, clearY]
        val onPixel = on.pixels[clearX, clearY]
        assertNotEquals(offPixel, onPixel, "the tint changes the interior pixel")
        assertColorNear(
            tinted(offPixel, color, FILL_ALPHA),
            onPixel,
            COLOR_TOLERANCE,
            "interior tint",
        )

        val greyPixels = countGreyLabelPixels(on)
        assertTrue(greyPixels >= 5, "expected grey class-name label pixels near bottom centre, got $greyPixels")
        assertEquals(0, countGreyLabelPixels(off), "no grey overlay label when the switch is off")
    }

    @Test
    fun `overlay colours are deterministic and distinct for every built-in list item`() {
        assertEquals(BUILT_IN_NAMES, LIST_ITEM_DEBUG_OVERLAY_NAMES.toSet())
        assertEquals(BUILT_IN_NAMES.size, LIST_ITEM_DEBUG_OVERLAY_NAMES.size, "no duplicate names")

        val colors = LIST_ITEM_DEBUG_OVERLAY_NAMES.map(::listItemDebugOverlayColor)
        assertEquals(BUILT_IN_NAMES.size, colors.toSet().size, "every built-in name has a distinct colour")
        colors.forEach { assertEquals(1f, it.alpha, "opaque overlay colour") }

        LIST_ITEM_DEBUG_OVERLAY_NAMES.forEach { name ->
            assertEquals(
                listItemDebugOverlayColor(name),
                listItemDebugOverlayColor(name),
                "deterministic colour for $name",
            )
        }
        assertNotEquals(
            listItemDebugOverlayColor("ImageNameCaptionListItem"),
            listItemDebugOverlayColor("LabelValueListItem"),
        )
        assertEquals(
            listItemDebugOverlayColor("CustomUnknownItem"),
            listItemDebugOverlayColor("CustomUnknownItem"),
            "unknown names get a deterministic fallback colour",
        )
    }

    @Test
    fun `list model content shows the overlay for label value and image name caption rows`() {
        val labelModel = labelValueModel()
        val imageModel = imageNameCaptionModel()
        val labelOn = captureRow(labelModel, SageRenderers(showListItemDebugOverlay = true))
        val imageOn = captureRow(imageModel, SageRenderers(showListItemDebugOverlay = true))
        val labelOff = captureRow(labelModel, SageRenderers())
        val imageOff = captureRow(imageModel, SageRenderers())

        val labelColor = listItemDebugOverlayColor("LabelValueListItem")
        val imageColor = listItemDebugOverlayColor("ImageNameCaptionListItem")
        assertNotEquals(labelColor, imageColor)

        assertBorderColor(labelOn, labelColor)
        assertBorderColor(imageOn, imageColor)
        assertNoBorder(labelOff, labelColor)
        assertNoBorder(imageOff, imageColor)

        assertEquals(labelOff.pixels.width, labelOn.pixels.width, "LabelValueListItem width")
        assertEquals(labelOff.pixels.height, labelOn.pixels.height, "LabelValueListItem height")
        assertEquals(imageOff.pixels.width, imageOn.pixels.width, "ImageNameCaptionListItem width")
        assertEquals(imageOff.pixels.height, imageOn.pixels.height, "ImageNameCaptionListItem height")
    }

    /** An app renderer that draws [CustomRowModel] itself and reports the modifier it is handed. */
    private fun customRowRenderers(overlay: Boolean, onModifier: (Modifier) -> Unit = {}) = SageRenderers(
        contentFor = { model ->
            if (model is CustomRowModel) {
                { _, _, _, modifier, _ ->
                    onModifier(modifier)
                    Box(modifier.fillMaxWidth().height(56.dp))
                }
            } else {
                null
            }
        },
        showListItemDebugOverlay = overlay,
    )

    /** An app renderer that passes the modifier it is handed on to a built-in row. */
    private fun delegatingRenderers(overlay: Boolean) = SageRenderers(
        contentFor = { model ->
            if (model is CustomRowModel) {
                { _, sink, _, modifier, padding ->
                    LabelValueListItem(labelValueModel(), sink, modifier, padding)
                }
            } else {
                null
            }
        },
        showListItemDebugOverlay = overlay,
    )

    /** Asserts [on] is [off] with exactly one overlay, named [name], on top. */
    private fun assertOneOverlay(name: String, off: CapturedRow, on: CapturedRow) {
        assertEquals(off.pixels.width, on.pixels.width, "width")
        assertEquals(off.pixels.height, on.pixels.height, "height")

        val color = listItemDebugOverlayColor(name)
        assertBorderColor(on, color)
        val x = (6f * on.density).roundToInt()
        val y = on.pixels.height / 2
        assertColorNear(
            tinted(off.pixels[x, y], color, FILL_ALPHA),
            on.pixels[x, y],
            COLOR_TOLERANCE,
            "one layer of tint",
        )
        assertTrue(countGreyLabelPixels(on) >= 5, "expected the grey $name label near the bottom centre")
    }

    @Test
    fun `an app rendered row shows the overlay named after its model type`() {
        val off = captureRow(CustomRowModel(), customRowRenderers(overlay = false))
        val on = captureRow(CustomRowModel(), customRowRenderers(overlay = true))
        assertOneOverlay("CustomRowModel", off, on)
    }

    @Test
    fun `an app renderer that delegates to a built-in row shows one overlay`() {
        val off = captureRow(CustomRowModel(), delegatingRenderers(overlay = false))
        val on = captureRow(CustomRowModel(), delegatingRenderers(overlay = true))
        assertOneOverlay("CustomRowModel", off, on)
    }

    @Test
    fun `with the switch off an app renderer is handed only the tagged modifier`() {
        var handed: Modifier? = null
        captureRow(CustomRowModel(), customRowRenderers(overlay = false) { handed = it })
        assertEquals<Modifier?>(Modifier.testTag("CustomRowModel"), handed)

        val delegated = captureRow(CustomRowModel(), delegatingRenderers(overlay = false))
        val baseline = captureDirectLabelValueRow(SageRenderers())
        assertPixelsEqual(baseline.pixels, delegated.pixels)
    }
}
