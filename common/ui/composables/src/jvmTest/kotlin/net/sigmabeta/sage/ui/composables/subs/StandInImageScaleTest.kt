package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.SageMaterialVectors
import net.sigmabeta.sage.ui.icons.CrossOutColor
import net.sigmabeta.sage.ui.icons.IcCrossOut24dp
import net.sigmabeta.sage.ui.vector
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The stand-ins show their whole icon in a frame of any shape.
 *
 * In a square frame an icon fills the padded frame whether it is cropped or fitted, so a square one,
 * drawn here with the layers spelled out, is the reference: the stand-in must match it in a square
 * frame, and in a tall or wide frame must show exactly that square in the middle with plain background
 * beyond it. A modifier the caller hands the error image applies to it as a whole, once.
 *
 * The density is pinned so that every frame is a whole number of pixels on a device too.
 */
@OptIn(ExperimentalTestApi::class)
class StandInImageScaleTest {
    @Test
    fun `the placeholder shows its whole icon in a tall and a wide frame`() = runComposeUiTest {
        assertKeepsItsShape(
            background = { MaterialTheme.colorScheme.surfaceVariant },
            reference = { SquarePlaceHolder() },
            standIn = { PlaceHolderImage(Icon.Album, Modifier.fillMaxSize()) },
        )
    }

    @Test
    fun `the error image shows its whole crossed-out icon in a tall and a wide frame`() = runComposeUiTest {
        assertKeepsItsShape(
            background = { MaterialTheme.colorScheme.errorContainer },
            reference = { SquareError() },
            standIn = { ErrorImage(Icon.Album, contentDescription = null, Modifier.fillMaxSize()) },
        )
    }

    @Test
    fun `a caller's padding shrinks the error image as a whole`() = runComposeUiTest {
        renderErrorWith(Modifier.padding(INSET.dp), referenceSize = SHORT - 2 * INSET)

        val expected = pixels("reference", SHORT - 2 * INSET, SHORT - 2 * INSET)
        assertSquareAt(expected, CALLER_COLOR, pixels("frame", SHORT, SHORT), INSET, INSET, "padded")
    }

    @Test
    fun `a caller's background stays behind the error image`() = runComposeUiTest {
        renderErrorWith(Modifier.background(CALLER_COLOR), referenceSize = SHORT)

        val expected = pixels("reference", SHORT, SHORT)
        assertSquareAt(expected, CALLER_COLOR, pixels("frame", SHORT, SHORT), 0, 0, "coloured")
    }

    @Test
    fun `a caller's tag is on the error image once`() = runComposeUiTest {
        renderErrorWith(Modifier.testTag("caller"), referenceSize = SHORT)

        onAllNodesWithTag("caller", useUnmergedTree = true).assertCountEquals(1)
    }

    /** The error image given [modifier], in a square [CALLER_COLOR] frame, beside its reference. */
    private fun ComposeUiTest.renderErrorWith(modifier: Modifier, referenceSize: Int) {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                MaterialTheme {
                    Row {
                        Box(Modifier.size(referenceSize.dp).testTag("reference")) { SquareError() }
                        Box(Modifier.size(SHORT.dp).background(CALLER_COLOR).testTag("frame")) {
                            ErrorImage(Icon.Album, contentDescription = null, modifier)
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.assertKeepsItsShape(
        background: @Composable () -> Color,
        reference: @Composable () -> Unit,
        standIn: @Composable () -> Unit,
    ) {
        var plain = Color.Unspecified
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                MaterialTheme {
                    plain = background()
                    Row {
                        Box(Modifier.size(SHORT.dp).testTag("reference")) { reference() }
                        Box(Modifier.size(SHORT.dp).testTag("square")) { standIn() }
                        Box(Modifier.size(SHORT.dp, LONG.dp).testTag("tall")) { standIn() }
                        Box(Modifier.size(LONG.dp, SHORT.dp).testTag("wide")) { standIn() }
                    }
                }
            }
        }

        val expected = pixels("reference", SHORT, SHORT)
        val ink = (0 until SHORT * SHORT).count { !same(expected[it % SHORT, it / SHORT], plain) }
        assertTrue(ink > SHORT, "the reference draws an icon: $ink pixels")

        val band = (LONG - SHORT) / 2
        assertSquareAt(expected, plain, pixels("square", SHORT, SHORT), left = 0, top = 0, "square")
        assertSquareAt(expected, plain, pixels("tall", SHORT, LONG), left = 0, top = band, "tall")
        assertSquareAt(expected, plain, pixels("wide", LONG, SHORT), left = band, top = 0, "wide")
    }

    private fun ComposeUiTest.pixels(tag: String, width: Int, height: Int): PixelMap {
        val pixels = onNodeWithTag(tag).captureToImage().toPixelMap()
        assertEquals(width to height, pixels.width to pixels.height, "the $tag frame's size")
        return pixels
    }

    /** [actual] is [square] with its corner at ([left], [top]), and [plain] everywhere else. */
    private fun assertSquareAt(
        square: PixelMap,
        plain: Color,
        actual: PixelMap,
        left: Int,
        top: Int,
        name: String,
    ) {
        for (y in 0 until actual.height) {
            for (x in 0 until actual.width) {
                val inSquare = x - left in 0 until square.width && y - top in 0 until square.height
                val expected = if (inSquare) square[x - left, y - top] else plain
                assertTrue(
                    same(expected, actual[x, y]),
                    "$name frame at ($x, $y): expected $expected, drew ${actual[x, y]}",
                )
            }
        }
    }

    /** Equal but for the rounding a GPU may give an antialiased edge. */
    private fun same(one: Color, other: Color): Boolean =
        abs(one.red - other.red) <= CHANNEL_TOLERANCE &&
            abs(one.green - other.green) <= CHANNEL_TOLERANCE &&
            abs(one.blue - other.blue) <= CHANNEL_TOLERANCE &&
            abs(one.alpha - other.alpha) <= CHANNEL_TOLERANCE

    @Composable
    private fun SquarePlaceHolder() {
        Layers(MaterialTheme.colorScheme.surfaceVariant) {
            CroppedAlbum(MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    @Composable
    private fun SquareError() {
        val container = MaterialTheme.colorScheme.errorContainer
        val error = MaterialTheme.colorScheme.error
        Layers(container) {
            CroppedAlbum(error)
            Image(
                imageVector = SageMaterialVectors.IcCrossOut24dp(
                    mapOf(CrossOutColor.Line to error, CrossOutColor.Halo to container),
                ),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    @Composable
    private fun Layers(background: Color, content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(background).padding(4.dp)) { content() }
    }

    @Composable
    private fun CroppedAlbum(tint: Color) {
        Image(
            imageVector = Icon.Album.vector(),
            colorFilter = ColorFilter.tint(tint),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }

    private companion object {
        const val SHORT = 60
        const val LONG = 200
        const val INSET = 10
        const val CHANNEL_TOLERANCE = 0.02f

        /** A colour no stand-in draws. */
        val CALLER_COLOR = Color(0xFFFF00FF)
    }
}
