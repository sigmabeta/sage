package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The shadow under an elevated circle. */
@OptIn(ExperimentalTestApi::class)
class ElevatedCircleUiTest {
    @Test
    fun theShadowIsGrayUnlessItIsTinted() {
        val plain = shadow(elevation = 8.dp)
        assertEquals(plain.red, plain.blue)
        assertTrue(plain.blue < 1f, "no shadow: $plain")

        val tinted = shadow(elevation = 8.dp, color = Color.Blue)
        assertTrue(tinted.blue > tinted.red, "not blue: $tinted")
    }

    @Test
    fun withoutElevationThereIsNoShadow() = assertEquals(Color.White, shadow(elevation = 0.dp))

    /** The color just below the circle, on white. */
    private fun shadow(elevation: Dp, color: Color = DefaultShadowColor): Color {
        var below = Color.Unspecified
        runComposeUiTest {
            setContent {
                Box(Modifier.testTag("box").background(Color.White).padding(20.dp)) {
                    ElevatedCircle(Modifier.size(68.dp, 60.dp), elevation, color) { Box(Modifier.size(60.dp)) }
                }
            }
            val pixels = onNodeWithTag("box").captureToImage().toPixelMap()
            below = pixels[pixels.width / 2, pixels.height - 18]
        }
        return below
    }
}
