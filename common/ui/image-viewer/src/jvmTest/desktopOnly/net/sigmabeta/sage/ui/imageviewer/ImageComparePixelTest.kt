package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.requestFocus
import coil3.asImage
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** What is really drawn: a flip that moves nothing, the highlight, the focus ring, and the image's own pixels. */
@OptIn(ExperimentalTestApi::class)
class ImageComparePixelTest {
    private val colors = lightColorScheme()

    /** Red, with [color] in the rectangle from [left], [top] to [right], [bottom]. */
    private fun CompareScene.serve(
        name: String,
        color: Color,
        area: Rect,
        width: Int = FIT_WIDTH,
        height: Int = FIT_HEIGHT,
    ) {
        val bitmap = ImageBitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.drawRect(Rect(0f, 0f, width.toFloat(), height.toFloat()), Paint().apply { this.color = RED })
        canvas.drawRect(area, Paint().apply { this.color = color })
        images.serve(name, bitmap.asSkiaBitmap().asImage())
    }

    private fun CompareScene.openChanged() {
        val area = Rect(20f, 20f, 60f, 40f)
        serve("b-old", BLUE, area)
        serve("b-new", GREEN, area)
        open(listOf(comparison("b", areas = listOf(FIRST_AREA))))
        awaitShown()
        settle()
    }

    private fun isNear(expected: Color, actual: Color) = abs(expected.red - actual.red) < 0.02f &&
        abs(expected.green - actual.green) < 0.02f && abs(expected.blue - actual.blue) < 0.02f

    private fun assertNear(expected: Color, actual: Color, message: String) =
        assertTrue(isNear(expected, actual), "$message: expected $expected, was $actual")

    private fun differences(one: PixelMap, other: PixelMap): List<Pair<Int, Int>> =
        (0 until one.height).flatMap { y -> (0 until one.width).map { it to y } }
            .filter { (x, y) -> one[x, y] != other[x, y] }

    @Test
    fun `a flip changes the pixels that differ and no others, at fit and zoomed`() = runCompareTest {
        openChanged()
        val new = pixels()
        press(Key.Spacebar)
        val changed = differences(new, pixels())
        // 20 to 60 and 20 to 40, 8 from the corner of the stage.
        assertEquals(28..67, changed.minOf { it.first }..changed.maxOf { it.first })
        assertEquals(28..47, changed.minOf { it.second }..changed.maxOf { it.second })
        assertEquals(40 * 20, changed.size)

        press(Key.Z)
        val zoomedOld = pixels()
        press(Key.Spacebar)
        val zoomed = differences(zoomedOld, pixels())
        // At four times the size, give or take the pixel that is blended.
        assertTrue(zoomed.minOf { it.first } in 76..80 && zoomed.maxOf { it.first } in 239..244)
        assertTrue(zoomed.minOf { it.second } in 76..80 && zoomed.maxOf { it.second } in 159..164)
    }

    /** [blended] is how far enlarged pixels are blended around the edge of what changed. */
    private fun assertFramed(pixels: PixelMap, changed: Color, left: Int, top: Int, blended: Int = 0) {
        val row = top + 10
        assertEquals(changed, pixels[left + blended, row], "what changed is as it is")
        if (blended == 0) assertEquals(RED, pixels[left - 1, row], "so is the gap to the frame")
        assertNear(colors.scrim, pixels[left - 3, row], "the inner edge")
        assertNear(colors.tertiaryFixed, pixels[left - 4, row], "the line")
        assertNear(colors.tertiaryFixed, pixels[left - 5, row], "the line")
        assertNear(colors.scrim, pixels[left - 6, row], "the outer edge")
        assertNear(colors.scrim.copy(alpha = 0.4f).compositeOver(RED), pixels[left - 9, row], "the rest")
    }

    @Test
    fun `the highlight frames the change and dims the rest, alike on both sides and at any scale`() = runCompareTest {
        openChanged()
        press(Key.H)
        assertFramed(pixels(), GREEN, left = 28, top = 28)
        press(Key.Spacebar)
        assertFramed(pixels(), BLUE, left = 28, top = 28)
        press(Key.Z)
        assertFramed(pixels(), BLUE, left = 80, top = 80, blended = 4)
        press(Key.Zero)
        press(Key.B)
        val both = pixels()
        val frame = (0 until both.width).filter { x ->
            (0 until both.height).any { y -> isNear(colors.tertiaryFixed, both[x, y]) }
        }
        assertTrue(frame.any { it < 199 } && frame.any { it > 200 }, "both have a frame")
    }

    private fun CompareScene.ringPixels(): Int {
        val roots = ui.onAllNodes(isRoot()).fetchSemanticsNodes()
        val main = roots.indices.maxBy { roots[it].boundsInRoot.width * roots[it].boundsInRoot.height }
        val pixels = ui.onAllNodes(isRoot())[main].captureToImage().toPixelMap()
        return (0 until pixels.height).sumOf { y ->
            (0 until pixels.width).count { x -> isNear(colors.secondary, pixels[x, y]) }
        }
    }

    @Test
    fun `a focused flip part draws the focus ring inside it`() = runCompareTest {
        resize(411, 768)
        open()
        awaitShown()
        settle()
        assertEquals(0, ringPixels(), "nothing is focused yet")
        ui.onNode(hasText("Both").and(hasClickAction())).requestFocus()
        settle()
        assertTrue(ringPixels() > 300, "the ring is drawn in the part, was ${ringPixels()} pixels")
    }

    @Test
    fun `a thin line ends the image outside it`() = runCompareTest {
        openChanged()
        val pixels = pixels()
        assertEquals(colors.surfaceContainerHighest, pixels[6, 200])
        assertEquals(colors.outlineVariant, pixels[7, 200])
        assertEquals(RED, pixels[8, 200])
    }

    /** How many pixels in the middle row are neither of the two colours that meet there. */
    private fun CompareScene.blended(): Int {
        val pixels = pixels()
        return (0 until pixels.width).count { pixels[it, STAGE_HEIGHT / 2] !in listOf(RED, GREEN) }
    }

    private fun CompareScene.zoomIn(scale: Float) {
        val factor = scale / this.scale
        ui.runOnIdle { state.zoomInSteps(factor) }
        settle()
        assertEquals(scale, this.scale, absoluteTolerance = 0.001f)
    }

    @Test
    fun `enlarged pixels are blended first and squares from six`() = runCompareTest {
        val right = Rect(192f, 0f, 384f, 376f)
        serve("b-old", GREEN, right)
        serve("b-new", GREEN, right)
        open(listOf(comparison("b")))
        awaitShown()
        zoomIn(5.9f)
        assertNotEquals(0, blended())
        zoomIn(6f)
        assertEquals(0, blended())
    }

    @Test
    fun `both versions follow the coarser one`() = runCompareTest {
        serve("b-old", GREEN, Rect(96f, 0f, 192f, 188f), width = 192, height = 188)
        serve("b-new", GREEN, Rect(192f, 0f, 384f, 376f))
        open(listOf(comparison("b")))
        awaitShown()
        ui.waitUntil(timeoutMillis = 5_000) { state.images.pixelsPerDp(items.single()) == 0.5f }
        zoomIn(2.9f)
        assertNotEquals(0, blended())
        zoomIn(3f)
        assertEquals(0, blended())
        press(Key.Spacebar)
        assertEquals(0, blended())
    }
}
