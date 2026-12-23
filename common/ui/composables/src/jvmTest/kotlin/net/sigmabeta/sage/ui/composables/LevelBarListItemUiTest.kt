package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.Level
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LevelBarListItemUiTest {
    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()
    private var colorScheme: ColorScheme? = null

    private fun memoryModel(
        levels: ImmutableList<Level> = persistentListOf(
            Level(id = "used", label = "Used", value = 25.0, valueText = "25 GB"),
            Level(id = "reserved", label = "Reserved", value = 10.0, valueText = "10 GB"),
            Level(id = "budget", label = "Budget", value = 20.0, valueText = "20 GB"),
        ),
        title: String? = "Memory",
        barDescription: String? = null,
    ) = LevelBarListModel(
        levelBarId = "memory",
        title = title,
        levels = levels,
        end = 32.0,
        startLabel = "0 GB",
        endLabel = "32 GB",
        barDescription = barDescription,
    )

    private fun ComposeUiTest.render(
        model: LevelBarListModel,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        width: Dp = 360.dp,
        background: Boolean = false,
    ) {
        setContent {
            MaterialTheme {
                colorScheme = MaterialTheme.colorScheme
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                        val rowModifier = if (background) {
                            Modifier
                                .width(width)
                                .background(MaterialTheme.colorScheme.background)
                                .testTag("row")
                        } else {
                            Modifier.width(width).testTag("row")
                        }
                        Box(rowModifier) {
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

    private fun blendOver(background: Color, foreground: Color, alpha: Float): Color {
        val bg = background.toArgb()
        val fg = foreground.toArgb()
        fun channel(argb: Int, shift: Int) = (argb shr shift) and 0xFF
        fun mix(shift: Int): Int {
            val base = channel(bg, shift)
            val top = channel(fg, shift)
            return (base * (1f - alpha) + top * alpha).roundToInt().coerceIn(0, 255)
        }
        return Color(mix(16), mix(8), mix(0), 255)
    }

    private fun channelsNearlyEqual(expected: Color, actual: Color, tolerance: Int = 4): Boolean {
        val expectedArgb = expected.toArgb()
        val actualArgb = actual.toArgb()
        fun channel(argb: Int, shift: Int) = (argb shr shift) and 0xFF
        return abs(channel(expectedArgb, 16) - channel(actualArgb, 16)) <= tolerance &&
            abs(channel(expectedArgb, 8) - channel(actualArgb, 8)) <= tolerance &&
            abs(channel(expectedArgb, 0) - channel(actualArgb, 0)) <= tolerance &&
            abs(channel(expectedArgb, 24) - channel(actualArgb, 24)) <= tolerance
    }

    private fun PixelMap.colorAt(xDp: Float, yDp: Float, density: Float): Color =
        this[(xDp * density).roundToInt().coerceIn(0, width - 1), (yDp * density).roundToInt().coerceIn(0, height - 1)]

    @Test
    fun `row has no click action and its legend items toggle`() = runComposeUiTest {
        render(memoryModel())
        onNodeWithTag("LevelBarListModel").assertHasNoClickAction()
        onNodeWithTag("LevelBarListItem.legend.used").assertHasClickAction()
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `a Level at or below the start keeps its legend item`() = runComposeUiTest {
        render(
            memoryModel(
                levels = persistentListOf(
                    Level(id = "used", label = "Used", value = 0.0, valueText = "0 GB"),
                    Level(id = "reserved", label = "Reserved", value = -5.0, valueText = "-5 GB"),
                    Level(id = "budget", label = "Budget", value = 12.0, valueText = "12 GB"),
                ),
            ),
        )
        onNodeWithText("Used").assertExists()
        onNodeWithText("0 GB").assertExists()
        onNodeWithText("Reserved").assertExists()
        onNodeWithText("-5 GB").assertExists()
        onNodeWithText("Budget").assertExists()
        onNodeWithText("12 GB").assertExists()
    }

    @Test
    fun `title labels legend labels and values are shown`() = runComposeUiTest {
        render(memoryModel())
        onNodeWithText("Memory").assertExists()
        onNodeWithText("Used").assertExists()
        onNodeWithText("25 GB").assertExists()
        onNodeWithText("Reserved").assertExists()
        onNodeWithText("10 GB").assertExists()
        onNodeWithText("Budget").assertExists()
        onNodeWithText("20 GB").assertExists()

        onNodeWithTag(LEVEL_BAR_START_LABEL_TAG).assertExists()
        onNodeWithTag(LEVEL_BAR_END_LABEL_TAG).assertExists()
        onNodeWithContentDescription("0 GB, 32 GB").assertExists()
        val barNode = onNodeWithTag(LEVEL_BAR_GRAPHIC_TAG).fetchSemanticsNode()
        assertEquals(
            listOf("0 GB, 32 GB"),
            barNode.config[SemanticsProperties.ContentDescription],
        )
    }

    @Test
    fun `bar node reads the description before the start and end labels`() = runComposeUiTest {
        render(memoryModel(barDescription = "Used is 5 GB over Budget"))
        onNodeWithContentDescription("Used is 5 GB over Budget, 0 GB, 32 GB").assertExists()
    }

    @Test
    fun `right-to-left puts the start at the right`() = runComposeUiTest {
        render(memoryModel(), layoutDirection = LayoutDirection.Rtl)
        val startBounds = onNodeWithTag(LEVEL_BAR_START_LABEL_TAG).fetchSemanticsNode().boundsInRoot
        val endBounds = onNodeWithTag(LEVEL_BAR_END_LABEL_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue(
            startBounds.left > endBounds.left,
            "start label should be on the right: start=$startBounds end=$endBounds",
        )
    }

    @Test
    fun `right-to-left mirrors the bar drawing`() = runComposeUiTest {
        val singleLevel = persistentListOf(
            Level(id = "used", label = "Used", value = 8.0, valueText = "8 GB"),
        )
        render(memoryModel(levels = singleLevel), layoutDirection = LayoutDirection.Rtl)
        val primary = checkNotNull(colorScheme).primary
        val pixels = onNodeWithTag("row").captureToImage().toPixelMap()
        val rightPixel = pixels.colorAt(xDp = 324f, yDp = BAR_CENTER_Y_DP, density = density.density)
        val leftPixel = pixels.colorAt(xDp = 36f, yDp = BAR_CENTER_Y_DP, density = density.density)
        assertTrue(
            channelsNearlyEqual(primary, rightPixel),
            "primary Level should be on the right in right-to-left: expected $primary got $rightPixel",
        )
        assertTrue(
            !channelsNearlyEqual(primary, leftPixel),
            "left side of the bar should not be primary: got $leftPixel",
        )
    }

    private fun stripeAt(u: Float, y: Float, period: Float, edgeMargin: Float): Boolean? {
        val value = mod(u + y, period)
        val half = period / 2f
        val distanceToEdge = if (value < half) {
            minOf(value, half - value)
        } else {
            minOf(value - half, period - value)
        }
        return if (distanceToEdge < edgeMargin) null else value < half
    }

    private fun mod(value: Float, period: Float): Float = ((value % period) + period) % period

    private fun stripeModel() = persistentListOf(
        Level(id = "used", label = "Used", value = 24.0, valueText = "24 GB"),
        Level(id = "reserved", label = "Reserved", value = 10.0, valueText = "10 GB"),
        Level(id = "budget", label = "Budget", value = 16.0, valueText = "16 GB"),
    )

    @Test
    fun `two stripe directions differ in the bar`() = runComposeUiTest {
        render(memoryModel(levels = stripeModel()))
        val primary = checkNotNull(colorScheme).primary
        val densityValue = density.density
        val barBounds = onNodeWithTag(LEVEL_BAR_GRAPHIC_TAG).fetchSemanticsNode().boundsInRoot
        val barLeft = barBounds.left
        val barWidth = barBounds.width
        val barMiddleY = barBounds.top + 12f * densityValue
        val pixels = onNodeWithTag("row").captureToImage().toPixelMap()
        val period = 8f * densityValue
        val edgeMargin = 0.75f * densityValue
        val xFirstCrossing = kotlin.math.round((10.0 / 32.0) * barWidth).toFloat()
        val xSecondCrossing = kotlin.math.round((16.0 / 32.0) * barWidth).toFloat()
        val xLevelEnd = kotlin.math.round((24.0 / 32.0) * barWidth).toFloat()
        val yIndex = barMiddleY.toInt()
        val y = yIndex + 0.5f - barMiddleY
        val barLeftIndex = barLeft.toInt()
        var forwardChecked = 0
        var backwardChecked = 0
        var directionsDiffer = 0
        val startIndex = barLeftIndex + xFirstCrossing.toInt() + 1
        val endIndex = barLeftIndex + xLevelEnd.toInt() - 1
        for (xIndex in startIndex until endIndex) {
            val x = xIndex + 0.5f - barLeft
            val actual = pixels[xIndex, yIndex]
            val actualIsStripe = channelsNearlyEqual(primary, actual, tolerance = 16)
            if (x < xSecondCrossing) {
                val expected = stripeAt(x, y, period, edgeMargin) ?: continue
                assertEquals(expected, actualIsStripe, "first striped part at x=$x")
                forwardChecked++
            } else if (x < xLevelEnd) {
                val expectedBackward = stripeAt(2f * xSecondCrossing - x, y, period, edgeMargin)
                if (expectedBackward != null) {
                    assertEquals(expectedBackward, actualIsStripe, "second striped part at x=$x")
                    backwardChecked++
                    val expectedForward = stripeAt(x, y, period, edgeMargin)
                    if (expectedForward != null && expectedForward != expectedBackward) {
                        directionsDiffer++
                    }
                }
            }
        }
        assertTrue(forwardChecked > 0, "checked pixels in the forward part")
        assertTrue(backwardChecked > 0, "checked pixels in the backward part")
        assertTrue(directionsDiffer > 0, "the two directions differ")
    }

    @Test
    fun `right-to-left mirrors the stripes`() = runComposeUiTest {
        render(memoryModel(levels = stripeModel()), layoutDirection = LayoutDirection.Rtl)
        val primary = checkNotNull(colorScheme).primary
        val densityValue = density.density
        val barBounds = onNodeWithTag(LEVEL_BAR_GRAPHIC_TAG).fetchSemanticsNode().boundsInRoot
        val barLeft = barBounds.left
        val barWidth = barBounds.width
        val barMiddleY = barBounds.top + 12f * densityValue
        val pixels = onNodeWithTag("row").captureToImage().toPixelMap()
        val period = 8f * densityValue
        val edgeMargin = 0.75f * densityValue
        val xSecondCrossing = kotlin.math.round((16.0 / 32.0) * barWidth).toFloat()
        val xFirstCrossing = kotlin.math.round((10.0 / 32.0) * barWidth).toFloat()
        val xEnd = kotlin.math.round((24.0 / 32.0) * barWidth).toFloat()
        val yIndex = barMiddleY.toInt()
        val y = yIndex + 0.5f - barMiddleY
        val barLeftIndex = barLeft.toInt()
        var checked = 0
        val startIndex = barLeftIndex + (barWidth - xEnd).toInt() + 1
        val endIndex = barLeftIndex + (barWidth - xFirstCrossing).toInt() - 1
        for (xIndex in startIndex until endIndex) {
            val screenX = xIndex + 0.5f - barLeft
            val logicalX = barWidth - screenX
            val u = if (logicalX < xSecondCrossing) {
                logicalX
            } else {
                2f * xSecondCrossing - logicalX
            }
            val expected = stripeAt(u, y, period, edgeMargin) ?: continue
            val actual = pixels[xIndex, yIndex]
            val actualIsStripe = channelsNearlyEqual(primary, actual, tolerance = 16)
            assertEquals(expected, actualIsStripe, "mirrored stripes at x=$logicalX")
            checked++
        }
        assertTrue(checked > 0, "checked mirrored stripe pixels")
    }

    @Test
    fun `a Level past the end extends the bar and draws a divider`() = runComposeUiTest {
        val pastEnd = persistentListOf(
            Level(id = "used", label = "Used", value = 40.0, valueText = "40 GB"),
        )
        render(memoryModel(levels = pastEnd))
        val scheme = checkNotNull(colorScheme)
        val densityValue = density.density
        val barBounds = onNodeWithTag(LEVEL_BAR_GRAPHIC_TAG).fetchSemanticsNode().boundsInRoot
        val barLeft = barBounds.left
        val barWidth = barBounds.width
        val barMiddleY = (barBounds.top + 12f * densityValue).roundToInt()
        val pixels = onNodeWithTag("row").captureToImage().toPixelMap()
        val endX = kotlin.math.round(0.8 * barWidth.toDouble())
        val dividerPixel = pixels[
            (barLeft + endX).roundToInt().coerceIn(0, pixels.width - 1),
            barMiddleY.coerceIn(0, pixels.height - 1),
        ]
        assertTrue(
            channelsNearlyEqual(scheme.onBackground, dividerPixel),
            "divider should be onBackground: expected ${scheme.onBackground} got $dividerPixel",
        )
        val rightStart = (barLeft + endX + 4f * densityValue).roundToInt().coerceIn(0, pixels.width - 1)
        val rightEnd = (barLeft + barWidth - 2f * densityValue).roundToInt().coerceIn(0, pixels.width - 1)
        val filled = (rightStart..rightEnd).any { x ->
            channelsNearlyEqual(scheme.primary, pixels[x, barMiddleY.coerceIn(0, pixels.height - 1)], tolerance = 16)
        }
        assertTrue(filled, "largest Level stripes fill the extended scale to the bar end")
    }

    @Test
    fun `start label is hidden on collision and still announced with the bar description`() = runComposeUiTest {
        val overEnd = persistentListOf(
            Level(id = "used", label = "Used", value = 400.0, valueText = "400 GB"),
        )
        render(
            memoryModel(
                levels = overEnd,
                barDescription = "Used is 396 GB over the end",
            ).copy(
                end = 4.0,
                startLabel = "0 GB",
                endLabel = "4 GB",
            ),
        )
        onNodeWithTag(LEVEL_BAR_START_LABEL_TAG).assertIsNotDisplayed()
        onNodeWithContentDescription("Used is 396 GB over the end, 0 GB, 4 GB").assertExists()
    }

    @Test
    fun `right-to-left places the end label under the extended divider`() = runComposeUiTest {
        val pastEnd = persistentListOf(
            Level(id = "used", label = "Used", value = 40.0, valueText = "40 GB"),
        )
        render(memoryModel(levels = pastEnd), layoutDirection = LayoutDirection.Rtl)
        val barBounds = onNodeWithTag(LEVEL_BAR_GRAPHIC_TAG).fetchSemanticsNode().boundsInRoot
        val startBounds = onNodeWithTag(LEVEL_BAR_START_LABEL_TAG).fetchSemanticsNode().boundsInRoot
        val endBounds = onNodeWithTag(LEVEL_BAR_END_LABEL_TAG).fetchSemanticsNode().boundsInRoot
        val endX = kotlin.math.round(0.8 * barBounds.width.toDouble()).toFloat()
        assertEquals(
            barBounds.right - endX,
            endBounds.center.x,
            absoluteTolerance = 1.5f * density.density,
        )
        assertEquals(
            barBounds.right,
            startBounds.right,
            absoluteTolerance = density.density,
        )
    }

    @Test
    fun `past the end shows stripes and gaps around the divider`() = runComposeUiTest {
        val pastEnd = persistentListOf(
            Level(id = "used", label = "Used", value = 40.0, valueText = "40 GB"),
        )
        render(memoryModel(levels = pastEnd), background = true)
        val scheme = checkNotNull(colorScheme)
        val densityValue = density.density
        val barBounds = onNodeWithTag(LEVEL_BAR_GRAPHIC_TAG).fetchSemanticsNode().boundsInRoot
        val barLeft = barBounds.left
        val barWidth = barBounds.width
        val barBodyTop = barBounds.top + 4f * densityValue
        val barHeight = 16f * densityValue
        val barMiddleY = barBodyTop + barHeight / 2f
        val pixels = onNodeWithTag("row").captureToImage().toPixelMap()
        val minInset = 1f * densityValue
        val endX = kotlin.math.round(0.8 * barWidth.toDouble()).toFloat()
            .coerceIn(minInset, (barWidth - minInset).coerceAtLeast(minInset))
        val dividerX = barLeft + endX
        assertDividerOverhangAndGap(scheme, pixels, densityValue, dividerX, barBodyTop, barHeight, barMiddleY)
        assertStripedPastDivider(scheme, pixels, densityValue, barLeft, barWidth, barMiddleY, dividerX)
    }

    private fun PixelMap.colorAtPixel(x: Float, y: Float): Color = this[
        x.roundToInt().coerceIn(0, width - 1),
        y.roundToInt().coerceIn(0, height - 1),
    ]

    private fun assertDividerOverhangAndGap(
        scheme: ColorScheme,
        pixels: PixelMap,
        densityValue: Float,
        dividerX: Float,
        barBodyTop: Float,
        barHeight: Float,
        barMiddleY: Float,
    ) {
        val above = pixels.colorAtPixel(dividerX, barBodyTop - 2f * densityValue)
        assertTrue(
            channelsNearlyEqual(scheme.onBackground, above, tolerance = 8),
            "divider should extend above the bar: expected ${scheme.onBackground} got $above",
        )
        val below = pixels.colorAtPixel(dividerX, barBodyTop + barHeight + 2f * densityValue)
        assertTrue(
            channelsNearlyEqual(scheme.onBackground, below, tolerance = 8),
            "divider should extend below the bar: expected ${scheme.onBackground} got $below",
        )
        val leftGap = pixels.colorAtPixel(dividerX - 2f * densityValue, barMiddleY)
        assertTrue(
            channelsNearlyEqual(scheme.background, leftGap, tolerance = 4),
            "clear gap left of divider: expected ${scheme.background} got $leftGap",
        )
        val rightGap = pixels.colorAtPixel(dividerX + 2f * densityValue, barMiddleY)
        assertTrue(
            channelsNearlyEqual(scheme.background, rightGap, tolerance = 4),
            "clear gap right of divider: expected ${scheme.background} got $rightGap",
        )
    }

    private fun assertStripedPastDivider(
        scheme: ColorScheme,
        pixels: PixelMap,
        densityValue: Float,
        barLeft: Float,
        barWidth: Float,
        barMiddleY: Float,
        dividerX: Float,
    ) {
        val yIndex = barMiddleY.toInt()
        val gapEdge = round(dividerX + 3f * densityValue).toInt() + 1
        val rightEdge = round(barLeft + barWidth - 2f * densityValue).toInt()
        var sawStripe = false
        var sawEmpty = false
        for (xIndex in gapEdge until rightEdge) {
            val color = pixels[xIndex, yIndex]
            if (channelsNearlyEqual(scheme.primary, color, tolerance = 16)) sawStripe = true
            if (channelsNearlyEqual(scheme.surfaceContainerHighest, color, tolerance = 4)) sawEmpty = true
        }
        assertTrue(sawStripe, "past the divider has stripe pixels")
        assertTrue(sawEmpty, "past the divider has empty pixels")
        val farXIndex = round(barLeft + barWidth - 2f * densityValue).toInt().coerceIn(0, pixels.width - 1)
        val farTop = round(barMiddleY - 5f * densityValue).toInt()
        val farBottom = round(barMiddleY + 5f * densityValue).toInt()
        var farStripe = false
        var farEmpty = false
        for (y in farTop..farBottom) {
            val color = pixels[farXIndex, y.coerceIn(0, pixels.height - 1)]
            if (channelsNearlyEqual(scheme.primary, color, tolerance = 16)) farStripe = true
            if (channelsNearlyEqual(scheme.surfaceContainerHighest, color, tolerance = 4)) farEmpty = true
        }
        assertTrue(farStripe, "stripes reach the bar's far end")
        assertTrue(farEmpty, "the far end shows empty pixels between stripes")
    }

    @Test
    fun `stripes show the lower Level tint then the empty colour`() = runComposeUiTest {
        render(memoryModel())
        val scheme = checkNotNull(colorScheme)
        val densityValue = density.density
        val barBounds = onNodeWithTag(LEVEL_BAR_GRAPHIC_TAG).fetchSemanticsNode().boundsInRoot
        val barLeft = barBounds.left
        val barWidth = barBounds.width
        val barMiddleY = barBounds.top + 12f * densityValue
        val pixels = onNodeWithTag("row").captureToImage().toPixelMap()
        val period = 8f * densityValue
        val edgeMargin = 1.5f * densityValue
        val xFirstCrossing = kotlin.math.round((10.0 / 32.0) * barWidth).toFloat()
        val xSecondCrossing = kotlin.math.round((20.0 / 32.0) * barWidth).toFloat()
        val xEnd = kotlin.math.round((25.0 / 32.0) * barWidth).toFloat()
        val yIndex = barMiddleY.toInt()
        val y = yIndex + 0.5f - barMiddleY
        val barLeftIndex = barLeft.toInt()
        val expectedTint = blendOver(scheme.surfaceContainerHighest, scheme.tertiary, 0.30f)
        var tintSamples = 0
        var emptySamples = 0
        for (xIndex in (barLeftIndex + xFirstCrossing.toInt() + 1) until (barLeftIndex + xSecondCrossing.toInt() - 1)) {
            val x = xIndex + 0.5f - barLeft
            if (stripeAt(x, y, period, edgeMargin) == false) {
                val actual = pixels[xIndex, yIndex]
                assertTrue(
                    channelsNearlyEqual(expectedTint, actual, tolerance = 4),
                    "10 to 20 should show tertiary at 0.30 over empty: expected $expectedTint got $actual",
                )
                tintSamples++
            }
        }
        for (xIndex in (barLeftIndex + xSecondCrossing.toInt() + 1) until (barLeftIndex + xEnd.toInt() - 1)) {
            val x = xIndex + 0.5f - barLeft
            val u = 2f * xSecondCrossing - x
            if (stripeAt(u, y, period, edgeMargin) == false) {
                val actual = pixels[xIndex, yIndex]
                assertTrue(
                    channelsNearlyEqual(scheme.surfaceContainerHighest, actual, tolerance = 4),
                    "20 to 25 should show the empty colour: expected ${scheme.surfaceContainerHighest} got $actual",
                )
                emptySamples++
            }
        }
        assertTrue(tintSamples > 0, "sampled between stripes from 10 to 20")
        assertTrue(emptySamples > 0, "sampled between stripes from 20 to 25")
    }

    @Test
    fun `start label stays visible when the rounded gap is the minimum`() = runComposeUiTest {
        val densityValue = 2.3375f
        setContent {
            MaterialTheme {
                colorScheme = MaterialTheme.colorScheme
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                ) {
                    CompositionLocalProvider(
                        LocalLayoutDirection provides LayoutDirection.Ltr,
                        LocalDensity provides Density(density = densityValue),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(with(LocalDensity.current) { 853.toDp() })
                                .testTag("row"),
                        ) {
                            LevelBarListItem(
                                model = LevelBarListModel(
                                    levelBarId = "density-gap",
                                    title = "Memory",
                                    levels = persistentListOf(
                                        Level(id = "used", label = "Used", value = 12.0, valueText = "12 GB"),
                                    ),
                                    end = 32.0,
                                    startLabel = "0 GB available at the start of the scale",
                                    endLabel = "32 GB total available at the end",
                                ),
                                actionSink = ActionSink { sent += it },
                                modifier = Modifier,
                                padding = rowPadding,
                            )
                        }
                    }
                }
            }
        }
        val barBounds = onNodeWithTag(LEVEL_BAR_GRAPHIC_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals(777, barBounds.width.roundToInt(), "bar should be 777 px wide: $barBounds")
        onNodeWithTag(LEVEL_BAR_START_LABEL_TAG).assertIsDisplayed()
    }

    private companion object {
        const val BAR_CENTER_Y_DP = 56f
    }
}
