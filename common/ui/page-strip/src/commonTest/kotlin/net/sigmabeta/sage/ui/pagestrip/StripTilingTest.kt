package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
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

    private fun List<Tile>.rects() = map { it.region }.toSet()
}
