package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class RowArrowButtonUiTest {
    private var colors: ColorScheme? = null

    private var direction by mutableStateOf(RowArrowDirection.Next)
    private var enabled by mutableStateOf(true)
    private var takesClicks by mutableStateOf(true)
    private var hovered by mutableStateOf(false)
    private var layoutDirection by mutableStateOf(LayoutDirection.Ltr)
    private var fontScale by mutableStateOf(1f)
    private var buttonClicks = 0
    private var underClicks = 0

    @Composable
    private fun Host() {
        val baseDensity = LocalDensity.current
        CompositionLocalProvider(
            LocalLayoutDirection provides layoutDirection,
            LocalDensity provides Density(baseDensity.density, fontScale = fontScale),
        ) {
            MaterialTheme {
                colors = MaterialTheme.colorScheme
                Box(
                    modifier = Modifier.size(HOST_SIZE).background(Color.White).testTag(HOST),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(UNDER)
                            .clickable { underClicks++ },
                    )
                    RowArrowButton(
                        direction = direction,
                        enabled = enabled,
                        takesClicks = takesClicks,
                        hovered = hovered,
                        onClick = { buttonClicks++ },
                    )
                }
            }
        }
    }

    private fun ComposeUiTest.showButton() {
        buttonClicks = 0
        underClicks = 0
        setContent { Host() }
    }

    private fun ComposeUiTest.capture(): PixelMap {
        waitForIdle()
        return onNodeWithTag(HOST).captureToImage().toPixelMap()
    }

    private fun ComposeUiTest.px(dp: Float): Float = dp * density.density

    private fun PixelMap.atCenter(density: Float, dxDp: Float, dyDp: Float = 0f): Color {
        val x = (width / 2f + dxDp * density).toInt().coerceIn(0, width - 1)
        val y = (height / 2f + dyDp * density).toInt().coerceIn(0, height - 1)
        return this[x, y]
    }

    private fun blend(base: Color, top: Color, alpha: Float): Color = Color(
        red = base.red * (1f - alpha) + top.red * alpha,
        green = base.green * (1f - alpha) + top.green * alpha,
        blue = base.blue * (1f - alpha) + top.blue * alpha,
        alpha = base.alpha,
    )

    private fun ComposeUiTest.clickHost(dxDp: Float = 0f) {
        val offset = Offset(px(40f + dxDp), px(40f))
        onNodeWithTag(HOST).performMouseInput {
            moveTo(offset)
            press()
            release()
        }
        waitForIdle()
    }

    @Test
    fun `resting button is a 40 dp inverseSurface circle`() = runComposeUiTest {
        showButton()
        val d = density.density
        val pixels = capture()
        val scheme = checkNotNull(colors)
        assertEquals(scheme.inverseSurface, pixels.atCenter(d, 14f))
        assertFalse(
            channelsNearlyEqual(scheme.inverseSurface, pixels.atCenter(d, 14f, 14f)),
            "the corner outside the circle is not button fill",
        )
    }

    @Test
    fun `button stays 40 dp at every font scale`() = runComposeUiTest {
        fontScale = 2f
        showButton()
        val d = density.density
        val pixels = capture()
        val scheme = checkNotNull(colors)
        assertEquals(scheme.inverseSurface, pixels.atCenter(d, 18f))
        assertFalse(
            channelsNearlyEqual(scheme.inverseSurface, pixels.atCenter(d, 22f), 8),
            "the circle does not grow past 40 dp at font scale 2",
        )
    }

    @Test
    fun `next points right and previous points left and both mirror right to left`() {
        fun captureOf(buttonDirection: RowArrowDirection, directionForLayout: LayoutDirection): List<Int> {
            var result: List<Int>? = null
            runComposeUiTest {
                direction = buttonDirection
                layoutDirection = directionForLayout
                showButton()
                result = capture().buffer.toList()
            }
            return checkNotNull(result)
        }
        val nextLtr = captureOf(RowArrowDirection.Next, LayoutDirection.Ltr)
        val nextRtl = captureOf(RowArrowDirection.Next, LayoutDirection.Rtl)
        val prevLtr = captureOf(RowArrowDirection.Previous, LayoutDirection.Ltr)
        val prevRtl = captureOf(RowArrowDirection.Previous, LayoutDirection.Rtl)

        assertFalse(nextLtr == nextRtl, "next mirrors in right to left")
        assertFalse(prevLtr == prevRtl, "previous mirrors in right to left")
        assertEquals(nextLtr, prevRtl, "next in left to right matches previous in right to left")
        assertEquals(prevLtr, nextRtl, "previous in left to right matches next in right to left")
    }

    @Test
    fun `pointer over the enabled button draws the hover state layer and the disabled one does not`() =
        runComposeUiTest {
            hovered = true
            showButton()
            val d = density.density
            val hoveredPixels = capture()
            val scheme = checkNotNull(colors)
            val expected = blend(scheme.inverseSurface, scheme.inverseOnSurface, 0.08f)
            assertTrue(
                channelsNearlyEqual(expected, hoveredPixels.atCenter(d, 14f)),
                "hover layer over the fill: expected $expected, got ${hoveredPixels.atCenter(d, 14f)}",
            )

            runOnIdle { enabled = false }
            val disabledHovered = capture()
            runOnIdle { hovered = false }
            val disabledResting = capture()

            assertEquals(
                scheme.inverseSurface,
                disabledHovered.atCenter(d, 14f),
                "a disabled button has no hover layer",
            )
            assertTrue(disabledHovered.buffer.contentEquals(disabledResting.buffer))
        }

    @Test
    fun `disabled button shows the icon at 38 percent opacity`() = runComposeUiTest {
        showButton()
        val d = density.density
        val enabledPixels = capture()
        val scheme = checkNotNull(colors)
        runOnIdle { enabled = false }
        val disabledPixels = capture()

        val radius = (12f * d).toInt()
        val cx = enabledPixels.width / 2
        val cy = enabledPixels.height / 2
        var bestX = cx
        var bestY = cy
        var bestDiff = -1f
        for (y in cy - radius..cy + radius) {
            for (x in cx - radius..cx + radius) {
                val fill = scheme.inverseSurface
                val pixel = enabledPixels[x, y]
                val diff = abs(pixel.red - fill.red) +
                    abs(pixel.green - fill.green) +
                    abs(pixel.blue - fill.blue)
                if (diff > bestDiff) {
                    bestDiff = diff
                    bestX = x
                    bestY = y
                }
            }
        }
        assertTrue(bestDiff > 0.2f, "found a drawn icon pixel (best diff $bestDiff)")
        val enabledIcon = enabledPixels[bestX, bestY]
        val disabledIcon = disabledPixels[bestX, bestY]
        val expected = blend(scheme.inverseSurface, enabledIcon, 0.38f)
        assertTrue(
            channelsNearlyEqual(expected, disabledIcon, 8),
            "disabled icon at 38 percent: expected $expected, got $disabledIcon",
        )
    }

    @Test
    fun `only the circle takes clicks and a disabled button swallows them`() = runComposeUiTest {
        showButton()
        clickHost(0f)
        assertEquals(1, buttonClicks, "the circle takes the click")
        assertEquals(0, underClicks, "the card under the circle does not")

        clickHost(28f)
        assertEquals(1, buttonClicks, "outside the circle the card is clicked")
        assertEquals(1, underClicks, "the rest of the host passes through")

        runOnIdle {
            enabled = false
            takesClicks = true
        }
        clickHost(0f)
        assertEquals(1, buttonClicks, "a disabled button sends nothing")
        assertEquals(1, underClicks, "a disabled button still swallows the click")

        runOnIdle { takesClicks = false }
        clickHost(0f)
        assertEquals(2, underClicks, "a button that takes no clicks lets the card underneath have them")
    }

    private companion object {
        const val HOST = "row-arrow-button-host"
        const val UNDER = "row-arrow-button-under"
        val HOST_SIZE = 80.dp
    }
}
