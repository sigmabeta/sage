package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StripTilingTest {
    @Test
    fun `the sample size is the largest power of two not above virtual pixels per screen pixel`() {
        // 3000 virtual px shown 500 px tall: 6 virtual px per screen px, so every 4th pixel will do.
        assertEquals(4, sampleSizeFor(imageHeight = 3000, fittedStripHeight = 500f, zoom = 1f))
    }

    @Test
    fun `zooming in picks a finer sample size`() {
        assertEquals(2, sampleSizeFor(imageHeight = 3000, fittedStripHeight = 500f, zoom = 2f))
        assertEquals(1, sampleSizeFor(imageHeight = 3000, fittedStripHeight = 500f, zoom = 4f))
    }

    @Test
    fun `the sample size never drops below one`() {
        assertEquals(1, sampleSizeFor(imageHeight = 3000, fittedStripHeight = 500f, zoom = 20f))
        assertEquals(1, sampleSizeFor(imageHeight = 300, fittedStripHeight = 500f, zoom = 1f))
    }

    @Test
    fun `the visible region undoes the pan and zoom and scales to virtual pixels`() {
        // A 12000 x 3000 virtual image fitted 2000 x 500 on screen (6 virtual px per content px),
        // zoomed 2x and panned so content x 500 sits at the viewport's left edge.
        val region = visibleRegion(
            viewport = Size(800f, 500f),
            scale = 2f,
            offset = Offset(-1000f, 0f),
            virtualPerContentPx = 6f,
            imageSize = IntSize(12000, 3000),
        )

        assertEquals(IntRect(3000, 0, 5400, 1500), region)
    }

    @Test
    fun `the visible region is clipped to the image`() {
        // A short strip centred vertically in a tall viewport: the viewport reaches past both edges.
        val region = visibleRegion(
            viewport = Size(400f, 800f),
            scale = 1f,
            offset = Offset(0f, 140f),
            virtualPerContentPx = 5f,
            imageSize = IntSize(6000, 2600),
        )

        assertEquals(IntRect(0, 0, 2000, 2600), region)
    }

    @Test
    fun `the visible region maps to the grid tiles it touches`() {
        // At sample size 2 a 512-pixel tile spans 1024 virtual px.
        val tiles = tilesCovering(
            region = IntRect(3000, 0, 5400, 1500),
            sampleSize = 2,
            imageSize = IntSize(12000, 3000),
            margin = 0,
        )

        val expected = listOf(0, 1024).flatMap { top ->
            listOf(2048, 3072, 4096, 5120).map { left -> Tile(IntRect(left, top, left + 1024, top + 1024), 2) }
        }
        assertEquals(expected.toSet(), tiles.toSet())
        assertEquals(expected.size, tiles.size)
    }

    @Test
    fun `tiles at the image's edge are cut to the image`() {
        val tiles = tilesCovering(
            region = IntRect(5800, 2900, 6000, 3000),
            sampleSize = 1,
            imageSize = IntSize(6000, 3000),
            margin = 0,
        )

        assertEquals(listOf(Tile(IntRect(5632, 2560, 6000, 3000), 1)), tiles)
    }

    @Test
    fun `the margin pulls in the neighbouring tiles`() {
        val withoutMargin = tilesCovering(IntRect(3100, 100, 3900, 400), 1, IntSize(12000, 3000), margin = 0)
        val withMargin = tilesCovering(IntRect(3100, 100, 3900, 400), 1, IntSize(12000, 3000), margin = 100)

        assertEquals(listOf(IntRect(3072, 0, 3584, 512), IntRect(3584, 0, 4096, 512)).toSet(), withoutMargin.rects())
        assertEquals(
            listOf(2560, 3072, 3584).map { IntRect(it, 0, it + 512, 512) }.toSet(),
            withMargin.rects(),
        )
    }

    @Test
    fun `the grid covers every visible region without gaps`() {
        val image = IntSize(9000, 2600)
        val regions = listOf(
            IntRect(0, 0, 9000, 2600),
            IntRect(1, 1, 2, 2),
            IntRect(4095, 1000, 7777, 2599),
            IntRect(8191, 0, 9000, 2600),
        )
        listOf(1, 2, 4).forEach { sampleSize ->
            regions.forEach { region ->
                val tiles = tilesCovering(region, sampleSize, image, margin = 0)
                val union = tiles.map { it.region }.reduce { a, b ->
                    IntRect(
                        minOf(a.left, b.left),
                        minOf(a.top, b.top),
                        maxOf(a.right, b.right),
                        maxOf(a.bottom, b.bottom),
                    )
                }
                val area = tiles.sumOf { it.region.width.toLong() * it.region.height }

                assertTrue(region.left >= union.left && region.top >= union.top, "$region at $sampleSize")
                assertTrue(region.right <= union.right && region.bottom <= union.bottom, "$region at $sampleSize")
                assertEquals(union.width.toLong() * union.height, area, "gap or overlap: $region at $sampleSize")
                assertTrue(tiles.all { it.sampleSize == sampleSize })
            }
        }
    }

    @Test
    fun `an empty region needs no tiles`() {
        assertEquals(emptyList(), tilesCovering(IntRect(100, 100, 100, 100), 1, IntSize(1000, 1000), margin = 0))
    }

    @Test
    fun `the base layer is one coarse tile per page`() {
        // 2600 virtual px tall: a sample size of 8 brings a page down to 325 px, under 512.
        val tiles = baseTiles(imageSize = IntSize(6000, 2600), pageCount = 3)

        assertEquals(
            listOf(
                Tile(IntRect(0, 0, 2000, 2600), 8),
                Tile(IntRect(2000, 0, 4000, 2600), 8),
                Tile(IntRect(4000, 0, 6000, 2600), 8),
            ),
            tiles,
        )
    }

    @Test
    fun `a small image's base layer is not shrunk`() {
        assertEquals(listOf(Tile(IntRect(0, 0, 400, 500), 1)), baseTiles(IntSize(400, 500), pageCount = 1))
    }

    /**
     * A document of five 2000 x 2600 Pages fitted 300 px tall, starting at content x 1016.5 in the
     * strip (after another document and a gap), seen at zooms and pans that put tile edges between
     * screen pixels.
     */
    private val seamImage = IntSize(10_000, 2600)
    private val seamOrigin = Offset(1016.5f, 7.25f)
    private val seamVirtualPerContentPx = 2600f / 300f
    private val seamViews = listOf(
        3.7f to Offset(-4123.37f, -211.6f),
        2.25f to Offset(-2890.81f, -40.13f),
        4f to Offset(-5001.5f, -333.33f),
        1.3f to Offset(-517.77f, 0.4f),
    )

    /** [rect], drawn in the strip's content, on screen under [scale] and [translation]. */
    private fun onScreen(rect: Rect, scale: Float, translation: Offset) =
        Rect(
            rect.left * scale + translation.x,
            rect.top * scale + translation.y,
            rect.right * scale + translation.x,
            rect.bottom * scale + translation.y,
        )

    private fun Float.isWholePixel() = abs(this - round(this)) < PIXEL_TOLERANCE

    /** Every layer of tiles at each of [seamViews], with where each tile lands on screen. */
    private fun drawnLayers(): List<Pair<String, Map<Tile, Rect>>> = seamViews.flatMap { (scale, translation) ->
        val sampleSize = sampleSizeFor(seamImage.height, 300f, scale)
        val grid = tilesCovering(IntRect(0, 0, seamImage.width, seamImage.height), sampleSize, seamImage, 0)
        listOf(grid, baseTiles(seamImage, pageCount = 5)).map { tiles ->
            "zoom $scale, pan $translation" to tiles.associateWith {
                val destination = tileDestination(it.region, seamOrigin, seamVirtualPerContentPx, scale, translation)
                onScreen(destination, scale, translation)
            }
        }
    }

    @Test
    fun `adjacent tiles meet on a whole screen pixel with no gap or overlap at any zoom and pan`() {
        drawnLayers().forEach { (view, drawn) ->
            drawn.forEach { (tile, rect) ->
                val where = "tile ${tile.region} at $view: $rect"
                // An edge between pixels is drawn part-covered by both tiles, which shows a seam.
                val edges = listOf(rect.left, rect.top, rect.right, rect.bottom)
                assertTrue(edges.all { it.isWholePixel() }, "edges off the pixel grid: $where")
                val right = drawn.keys.firstOrNull { it.region.topLeft == tile.region.topRight }
                val below = drawn.keys.firstOrNull { it.region.topLeft == tile.region.bottomLeft }
                right?.let { assertEquals(rect.right, drawn.getValue(it).left, "gap or overlap to the right: $where") }
                below?.let { assertEquals(rect.bottom, drawn.getValue(it).top, "gap or overlap below: $where") }
            }
        }
    }

    @Test
    fun `a tile is drawn within half a screen pixel of its place`() {
        seamViews.forEach { (scale, translation) ->
            val sampleSize = sampleSizeFor(seamImage.height, 300f, scale)
            val tiles = tilesCovering(IntRect(0, 0, seamImage.width, seamImage.height), sampleSize, seamImage, 0)
            tiles.forEach { tile ->
                val drawn = onScreen(
                    tileDestination(tile.region, seamOrigin, seamVirtualPerContentPx, scale, translation),
                    scale,
                    translation,
                )
                val exactLeft = (seamOrigin.x + tile.region.left / seamVirtualPerContentPx) * scale + translation.x
                val exactTop = (seamOrigin.y + tile.region.top / seamVirtualPerContentPx) * scale + translation.y
                val view = "tile ${tile.region} at zoom $scale, pan $translation"
                assertTrue(abs(drawn.left - exactLeft) <= HALF_PIXEL, "left ${drawn.left}, exactly $exactLeft: $view")
                assertTrue(abs(drawn.top - exactTop) <= HALF_PIXEL, "top ${drawn.top}, exactly $exactTop: $view")
            }
        }
    }

    private fun List<Tile>.rects() = map { it.region }.toSet()

    private companion object {
        /** How near a whole pixel an edge must be: float error over a strip tens of thousands of pixels wide. */
        const val PIXEL_TOLERANCE = 0.01f

        const val HALF_PIXEL = 0.5f + PIXEL_TOLERANCE
    }
}
