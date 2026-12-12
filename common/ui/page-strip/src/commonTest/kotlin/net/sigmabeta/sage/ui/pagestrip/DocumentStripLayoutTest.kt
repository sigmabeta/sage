package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pages and documents are 0-based. A page aspect of 0.5 with a viewport 1000 tall gives
 * height-fitted Pages 500 wide; in a viewport 400 wide they fit its width and are 400 wide.
 */
class DocumentStripLayoutTest {
    /** Two two-Page documents, 400-wide Pages, a 40 gap: Pages start at 0, 400, 840 and 1240. */
    private val twoByTwo = DocumentStripLayout(
        documents = listOf(StripDocumentShape(2, 0.5f), StripDocumentShape(2, 0.5f)),
        viewportWidth = 400f,
        viewportHeight = 1000f,
        gap = 40f,
    )

    @Test
    fun pagesAreAddressedByDocumentAndByGlobalIndex() {
        val layout = DocumentStripLayout(
            documents = listOf(StripDocumentShape(3, 0.5f), StripDocumentShape(1, 0.5f), StripDocumentShape(2, 0.5f)),
            viewportWidth = 400f,
            viewportHeight = 1000f,
        )

        assertEquals(6, layout.pageCount)
        assertEquals(3, layout.globalIndex(PagePosition(document = 1, page = 0)))
        assertEquals(5, layout.globalIndex(PagePosition(document = 2, page = 1)))
        assertEquals(PagePosition(document = 0, page = 2), layout.positionOf(2))
        assertEquals(PagePosition(document = 1, page = 0), layout.positionOf(3))
        assertEquals(PagePosition(document = 2, page = 0), layout.positionOf(4))
    }

    @Test
    fun everyPageOfALongUnevenStripIsFoundByIndexAndByPosition() {
        val documents = List(LONG_STRIP) {
            StripDocumentShape(pageCount = 1 + it % 4, pageAspect = 0.5f + (it % 3) * 0.25f)
        }
        val layout = DocumentStripLayout(documents, 400f, viewportHeight = 1000f, zoom = 1.5f, gap = 40f)

        var page = 0
        documents.forEachIndexed { document, shape ->
            repeat(shape.pageCount) { inDocument ->
                assertEquals(PagePosition(document, inDocument), layout.positionOf(page))
                val centred = layout.pageStart(page) + layout.pageWidth(page) / 2f - layout.viewportWidth / 2f
                assertEquals(page, layout.pageUnderViewportCentre(centred), "page $page under the centre")
                page++
            }
            if (document > 0) {
                // Either side of the middle of the gap before this document.
                val middle = layout.documentStart(document) - layout.zoomedGap / 2f - layout.viewportWidth / 2f
                val first = layout.globalIndex(PagePosition(document, 0))
                assertEquals(first, layout.pageUnderViewportCentre(middle + 1f))
                assertEquals(first - 1, layout.pageUnderViewportCentre(middle - 1f))
            }
        }
        assertEquals(page, layout.pageCount)
    }

    @Test
    fun theGapSitsOnlyBetweenDocuments() {
        assertEquals(0f, twoByTwo.pageStart(0), TOLERANCE)
        assertEquals(400f, twoByTwo.pageStart(1), TOLERANCE)
        assertEquals(840f, twoByTwo.pageStart(2), TOLERANCE)
        assertEquals(1240f, twoByTwo.pageStart(3), TOLERANCE)
        assertEquals(1640f, twoByTwo.stripWidth, TOLERANCE)
        assertEquals(0f, twoByTwo.documentStart(0), TOLERANCE)
        assertEquals(800f, twoByTwo.documentEnd(0), TOLERANCE)
        assertEquals(840f, twoByTwo.documentStart(1), TOLERANCE)
        assertEquals(1640f, twoByTwo.documentEnd(1), TOLERANCE)
    }

    @Test
    fun theGapScalesWithZoomLikeThePages() {
        val zoomed = twoByTwo.copy(zoom = 2f)

        assertEquals(800f, zoomed.pageWidth(0), TOLERANCE)
        assertEquals(1680f, zoomed.pageStart(2), TOLERANCE)
        assertEquals(3280f, zoomed.stripWidth, TOLERANCE)
    }

    @Test
    fun theGapCountsInFullyVisible() {
        // 500-wide Pages, a 100 gap: Page 0 spans 0..500 and Page 1 spans 600..1100.
        val layout = DocumentStripLayout(
            documents = listOf(StripDocumentShape(1, 0.5f), StripDocumentShape(1, 0.5f)),
            viewportWidth = 1000f,
            viewportHeight = 1000f,
            gap = 100f,
        )

        assertTrue(layout.isFullyVisible(0, offset = 0f))
        assertFalse(layout.isFullyVisible(1, offset = 0f))
        assertFalse(layout.isFullyVisible(0, offset = 100f))
        assertTrue(layout.isFullyVisible(1, offset = 100f))
    }

    @Test
    fun aCentreInTheGapBelongsToTheNearerPage() {
        // 400-wide Pages, a 100 gap: Page 1 starts at 500, so the gap's middle is at 450.
        val layout = DocumentStripLayout(
            documents = listOf(StripDocumentShape(1, 0.5f), StripDocumentShape(1, 0.5f)),
            viewportWidth = 400f,
            viewportHeight = 1000f,
            gap = 100f,
        )

        assertEquals(0, layout.pageUnderViewportCentre(offset = 240f))
        assertEquals(1, layout.pageUnderViewportCentre(offset = 260f))
    }

    @Test
    fun clampingWithinADocumentStopsAtItsEdges() {
        assertEquals(840f, twoByTwo.clampOffsetWithin(document = 1, offset = 0f), TOLERANCE)
        assertEquals(1240f, twoByTwo.clampOffsetWithin(document = 1, offset = 5000f), TOLERANCE)
        assertEquals(400f, twoByTwo.clampOffsetWithin(document = 0, offset = 500f), TOLERANCE)
        assertEquals(1240f, twoByTwo.clampOffset(5000f), TOLERANCE)
        assertEquals(0f, twoByTwo.clampOffset(-10f), TOLERANCE)
    }

    @Test
    fun aDocumentNoWiderThanTheViewportIsCentredWhenClampedWithin() {
        // 500-wide Pages in a 1500 viewport: document 0 spans 0..500, document 1 500..2000.
        val layout = DocumentStripLayout(
            documents = listOf(StripDocumentShape(1, 0.5f), StripDocumentShape(3, 0.5f)),
            viewportWidth = 1500f,
            viewportHeight = 1000f,
        )

        assertEquals(-500f, layout.clampOffsetWithin(document = 0, offset = 300f), TOLERANCE)
        assertEquals(500f, layout.clampOffsetWithin(document = 1, offset = 0f), TOLERANCE)
    }

    @Test
    fun documentsWithDifferentAspectsHaveTheirOwnPageWidthAndWideness() {
        // In an 800 x 1000 viewport, a 0.5 Page is 500 wide and a square one fits the width, 800.
        val layout = DocumentStripLayout(
            documents = listOf(StripDocumentShape(1, 0.5f), StripDocumentShape(2, 1f)),
            viewportWidth = 800f,
            viewportHeight = 1000f,
        )

        assertEquals(500f, layout.pageWidth(0), TOLERANCE)
        assertEquals(800f, layout.pageWidth(1), TOLERANCE)
        assertEquals(1300f, layout.pageStart(2), TOLERANCE)
        assertEquals(2100f, layout.stripWidth, TOLERANCE)
        assertTrue(layout.isWide(document = 0))
        assertFalse(layout.isWide(document = 1))
        assertEquals(1, layout.fullyVisibleCount(document = 0))
        assertEquals(1, layout.fullyVisibleCount(document = 1))
    }

    private companion object {
        const val LONG_STRIP = 200

        const val TOLERANCE = 0.01f
    }
}
