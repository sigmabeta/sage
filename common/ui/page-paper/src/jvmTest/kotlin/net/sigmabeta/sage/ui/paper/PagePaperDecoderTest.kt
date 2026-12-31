package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.testing.setUpSkiko
import java.awt.image.BufferedImage
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The wrapper as a strip uses it: tile by tile, from several coroutines, over Pages of any kind. */
class PagePaperDecoderTest {
    @BeforeTest
    fun setUp() = setUpSkiko()

    private val grey = ScanFixtures.grey()
    private val page = IntRect(0, 0, grey.width, grey.height)
    private val tile = IntRect(1024, 1536, 1536, 2048)

    /** Ink on transparency, the size of [grey]. */
    private fun typeset() = BufferedImage(grey.width, grey.height, BufferedImage.TYPE_INT_ARGB).apply {
        for (y in 100 until height step 25) for (x in 100 until width - 100) setRGB(x, y, 0xC0000000.toInt())
    }

    @Test
    fun aTileMatchesTheSamePartOfALargerOne() = runTest {
        val decoder = PagePaperDecoder(ImageDecoder(grey), PagePaper.DARK)
        val whole = decoder.decodeRegion(page, 1).pixels()

        val part = decoder.decodeRegion(tile, 1)

        val expected = IntArray(part.width * part.height) { i ->
            whole[(tile.top + i / part.width) * page.width + tile.left + i % part.width]
        }
        val furthest = part.pixels().zip(expected).maxOf { (tile, larger) -> Color(tile).distanceTo(Color(larger)) }
        assertTrue(furthest < 0.02f, "differs by $furthest")
    }

    @Test
    fun theFirstTileOfAPageLooksAsItDoesLater() = runTest {
        val first = PagePaperDecoder(ImageDecoder(grey), PagePaper.GENTLE).decodeRegion(tile, 1)
        val seasoned = PagePaperDecoder(ImageDecoder(grey), PagePaper.GENTLE)
        seasoned.decodeRegion(page, 8)
        seasoned.decodeRegion(page, 4)

        assertContentEquals(seasoned.decodeRegion(tile, 1).pixels(), first.pixels())
    }

    @Test
    fun aTypesetPageBesideAScanIsLeftAlone() = runTest {
        val across = IntRect(page.width - 256, 1024, page.width + 256, 1536)
        val alone = PagePaperDecoder(ImageDecoder(typeset()), PagePaper.GENTLE)
            .decodeRegion(IntRect(0, 1024, 256, 1536), 1).pixels()

        val shown = PagePaperDecoder(ImageDecoder(grey, typeset()), PagePaper.GENTLE).decodeRegion(across, 1)

        val right = IntArray(256 * 512).also { shown.readPixels(it, startX = 256, width = 256, height = 512) }
        assertContentEquals(alone, right)
        val edge = IntArray(200 * 512).also { shown.readPixels(it, startX = 50, width = 200, height = 512) }
        val paper = edge.count { Color(it).distanceTo(PagePaper.GENTLE.paperColor) < 0.08f }
        assertTrue(paper > edge.size * 0.9f, "only $paper of ${edge.size} pixels of the scan are paper")
    }

    /** The strip's first layer is every Page whole, within 512 pixels: that render is enough to judge a Page by. */
    @Test
    fun theStripsFirstLayerCostsNoExtraRender() = runTest {
        val inner = ImageDecoder(grey)
        val decoder = PagePaperDecoder(inner, PagePaper.DARK)

        decoder.decodeRegion(page, 8)
        decoder.decodeRegion(tile, 1)

        assertEquals(listOf(page to 8, tile to 1), inner.requests)
    }

    @Test
    fun tilesAskedForTogetherLookAtTheirPageOnce() = runTest {
        val inner = ImageDecoder(grey)
        val decoder = PagePaperDecoder(inner, PagePaper.DARK)

        List(6) { async { decoder.decodeRegion(tile, 1) } }.awaitAll()

        assertEquals(1, inner.requests.count { it == page to 8 })
        assertEquals(7, inner.requests.size)
    }

    @Test
    fun theDocumentsShapeAndClosingPassThrough() {
        val inner = ImageDecoder(grey, grey)
        val decoder = PagePaperDecoder(inner, PagePaper.LIGHT)

        assertEquals(2, decoder.pageCount)
        assertEquals(inner.imageSize, decoder.imageSize)
        assertEquals(inner.pageAspectRatio, decoder.pageAspectRatio)
        decoder.close()
        assertTrue(inner.closed)
    }

    @Test
    fun aSourceOpensDocumentsOnItsPaper() = runTest {
        val source = PagePaperSource({ ImageDecoder(typeset()) }, PagePaper.DARK)

        val shown = source.open(ScanFixtures.config).decodeRegion(IntRect(0, 0, 50, 50), 1)

        assertTrue(shown.pixels().all { it == 0xFF000000.toInt() })
    }

    @Test
    fun aDocumentWithNoPagesFailsToOpenAndIsClosed() = runTest {
        val empty = ImageDecoder()

        assertFailsWith<IllegalStateException> { PagePaperSource({ empty }, PagePaper.DARK).open(ScanFixtures.config) }
        assertTrue(empty.closed)
    }

    /** Apps store the name. */
    @Test
    fun theStoredNamesStay() {
        assertEquals(setOf("LIGHT", "DARK", "GENTLE"), PagePaper.entries.map { it.name }.toSet())
    }
}
