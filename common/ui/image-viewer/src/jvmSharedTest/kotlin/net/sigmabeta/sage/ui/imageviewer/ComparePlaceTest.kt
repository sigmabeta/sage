package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComparePlaceTest {
    /** Fits at 1: 400 by 800 with 8 on each side. */
    private val view = CompareView(Size(400f, 800f), Size(416f, 816f), density = 1f, largestScale = 16f)

    private fun assertNear(expected: Offset, actual: Offset) =
        assertTrue((expected - actual).getDistance() < 0.01f, "expected $expected, was $actual")

    private fun area(left: Int, top: Int, right: Int, bottom: Int) = DpRect(left.dp, top.dp, right.dp, bottom.dp)

    @Test
    fun `fit leaves 8 dp on each side, and stops at twice the size`() {
        assertEquals(1f, view.fit)
        assertEquals(Offset(8f, 8f), view.offsetOf(null))
        assertEquals(0.5f, view.copy(viewport = Size(1_000f, 416f)).fit)
        assertEquals(0.5f, view.copy(viewport = Size(216f, 4_000f)).fit)
        assertEquals(2f, view.copy(viewport = Size(4_000f, 4_000f)).fit)
    }

    @Test
    fun `fit is in dp, whatever the density`() {
        val dense = view.copy(viewport = view.viewport * 2.5f, density = 2.5f)
        assertEquals(1f, dense.fit)
        assertEquals(Offset(20f, 20f), dense.offsetOf(null))
    }

    @Test
    fun `a display without room still has a scale`() {
        assertTrue(view.copy(viewport = Size.Zero).fit > 0f)
        assertTrue(view.copy(viewport = Size(5f, 5f)).fit > 0f)
    }

    @Test
    fun `zooming keeps what is under the point there`() {
        val around = Offset(108f, 208f)
        val zoom = view.zoomBy(null, 2f, around)
        assertEquals(2f, view.scaleOf(zoom))
        // The image's point 100, 200 was there.
        assertNear(around, view.offsetOf(zoom) + Offset(100f, 200f) * 2f)
        val closer = view.zoomBy(zoom, 1.5f, around)
        assertNear(around, view.offsetOf(closer) + Offset(100f, 200f) * 3f)
    }

    @Test
    fun `zooming never leaves a gap at an edge the image reaches`() {
        val zoom = view.zoomBy(null, 2f, Offset.Zero)
        assertNear(Offset.Zero, view.offsetOf(zoom))
    }

    @Test
    fun `it can't be smaller than fit, and snaps to it on the way there`() {
        val zoom = assertNotNull(view.zoomBy(null, 2f, Offset.Zero))
        assertNull(view.zoomBy(zoom, 0.1f, Offset.Zero))
        assertNull(view.zoomBy(zoom, 0.52f, Offset.Zero))
        assertNotNull(view.zoomBy(zoom, 0.6f, Offset.Zero))
        assertNull(view.zoomBy(null, 0.5f, Offset.Zero))
    }

    @Test
    fun `a slow zoom gets away from fit, and a pinch that ends near it is fit`() {
        val slow = assertNotNull(view.zoomBy(null, 1.01f, Offset.Zero))
        assertTrue(view.isZoomed(slow))
        assertNull(view.snap(slow))
        val zoomed = view.zoomBy(null, 1.2f, Offset.Zero)
        assertEquals(zoomed, view.snap(zoomed))
        assertNull(view.snap(null))
    }

    @Test
    fun `it ends at the largest scale, which fit may pass`() {
        val zoom = view.zoomBy(null, 1_000f, Offset.Zero)
        assertEquals(16f, view.scaleOf(zoom))
        assertEquals(zoom, view.zoomBy(zoom, 2f, Offset.Zero))
        val coarse = view.copy(largestScale = 0.5f)
        assertEquals(1f, coarse.scaleOf(null))
        assertNull(coarse.zoomBy(null, 2f, Offset.Zero))
    }

    @Test
    fun `panning stops at the edges, and does nothing at fit`() {
        val zoom = view.zoomBy(null, 2f, Offset.Zero)
        assertNear(Offset(-50f, -60f), view.offsetOf(view.panBy(zoom, Offset(-50f, -60f))))
        assertNear(Offset(-384f, -784f), view.offsetOf(view.panBy(zoom, Offset(-9_999f, -9_999f))))
        assertNear(Offset.Zero, view.offsetOf(view.panBy(zoom, Offset(9_999f, 9_999f))))
        assertNull(view.panBy(null, Offset(-50f, -60f)))
    }

    @Test
    fun `an axis that still fits stays in the middle`() {
        val wide = CompareView(Size(1_000f, 100f), Size(516f, 516f), density = 1f)
        val zoom = wide.zoomBy(null, 2f, Offset.Zero)
        assertNear(Offset(0f, 208f), wide.offsetOf(zoom))
        assertNear(Offset(-10f, 208f), wide.offsetOf(wide.panBy(zoom, Offset(-10f, -10f))))
    }

    @Test
    fun `another display keeps the point in the middle, and coming back is the same place`() {
        val zoom = assertNotNull(view.panBy(view.zoomBy(null, 4f, Offset.Zero), Offset(-300f, -700f)))
        val larger = view.copy(viewport = Size(900f, 500f))
        val middle = (Offset(450f, 250f) - larger.offsetOf(zoom)) / larger.scaleOf(zoom)
        assertNear(zoom.centre, middle)
        assertEquals(4f, larger.scaleOf(zoom))
        assertNear(Offset(-300f, -700f), view.offsetOf(zoom))
    }

    @Test
    fun `a zoom that fits another display is fitted there, and comes back`() {
        val zoom = view.zoomBy(null, 1.5f, Offset.Zero)
        val larger = view.copy(viewport = Size(4_000f, 4_000f))
        assertFalse(larger.isZoomed(zoom))
        assertEquals(2f, larger.scaleOf(zoom))
        assertEquals(1.5f, view.scaleOf(zoom))
    }

    @Test
    fun `a motion keeps one point in place, from fit and back`() {
        val around = Offset(208f, 308f)
        val zoom = view.zoomBy(null, 3f, around)
        listOf(0f, 0.3f, 0.7f, 1f).forEach { done ->
            val now = view.between(null, zoom, done)
            assertTrue(abs(1f + 2f * done - now.scale) < 0.001f)
            val point = view.offsetOf(now) + Offset(200f, 300f) * now.scale
            assertTrue((point - around).getDistance() < 8.1f, "at $done it was at $point")
        }
        assertNear(view.offsetOf(zoom), view.offsetOf(view.between(null, zoom, 1f)))
    }

    @Test
    fun `a small change is in the middle at four times its size`() {
        val zoom = view.zoomTo(area(180, 390, 220, 410))
        assertEquals(4f, view.scaleOf(zoom))
        assertNear(Offset(208f - 200f * 4, 408f - 400f * 4), view.offsetOf(zoom))
    }

    @Test
    fun `a change is as large as it fits with its margin, but at least twice fit`() {
        // 416 / (112 + 48) = 2.6
        assertEquals(2.6f, view.scaleOf(view.zoomTo(area(100, 100, 212, 120))))
        assertEquals(2f, view.scaleOf(view.zoomTo(area(100, 100, 300, 120))))
    }

    @Test
    fun `a change larger than the display starts 24 dp from the edge`() {
        val zoom = view.zoomTo(area(50, 100, 390, 700))
        assertEquals(2f, view.scaleOf(zoom))
        assertNear(Offset(24f - 100f, 24f - 200f), view.offsetOf(zoom))
    }

    @Test
    fun `a change at a corner goes no further than the edge`() {
        assertNear(Offset.Zero, view.offsetOf(view.zoomTo(area(0, 0, 10, 10))))
    }

    @Test
    fun `a change is never larger than the largest scale`() {
        assertEquals(3f, view.copy(largestScale = 3f).scaleOf(view.copy(largestScale = 3f).zoomTo(area(0, 0, 10, 10))))
    }

    @Test
    fun `the changes go from the cause at the top down, then from the left`() {
        val logo = area(300, 10, 320, 30)
        val title = area(20, 33, 200, 50)
        val second = area(0, 34, 10, 50)
        val right = area(200, 90, 210, 100)
        val left = area(10, 90, 20, 100)
        // The title starts 23 dp below the topmost one, the second one 24.
        assertEquals(listOf(title, logo, second, left, right), changesInOrder(listOf(right, second, left, logo, title)))
        assertEquals(emptyList(), changesInOrder(emptyList()))
    }

    @Test
    fun `both images take the larger width and the larger height`() {
        assertEquals(Size(400f, 900f), sizeOfBoth(Size(400f, 800f), Size(300f, 900f)))
        assertEquals(Size(300f, 900f), sizeOfBoth(null, Size(300f, 900f)))
        assertEquals(Size(400f, 800f), sizeOfBoth(Size(400f, 800f), null))
    }

    @Test
    fun `the largest scale is 16 of the display's pixels for one of the image's`() {
        assertEquals(16f, largestScale(pixelsPerDp = 1f, density = 1f))
        assertEquals(8f, largestScale(pixelsPerDp = 1f, density = 2f))
        assertEquals(4f, largestScale(pixelsPerDp = 0.5f, density = 2f))
    }

    @Test
    fun `pixels are sharp from 6 of the display's`() {
        assertFalse(isSharp(scale = 5.9f, pixelsPerDp = 1f, density = 1f))
        assertTrue(isSharp(scale = 6f, pixelsPerDp = 1f, density = 1f))
        assertTrue(isSharp(scale = 3f, pixelsPerDp = 1f, density = 2f))
        assertFalse(isSharp(scale = 3f, pixelsPerDp = 2f, density = 2f))
    }
}
