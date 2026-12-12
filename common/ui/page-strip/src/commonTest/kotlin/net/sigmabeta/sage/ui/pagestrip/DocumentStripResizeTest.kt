package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test
import kotlin.test.assertEquals

/** Pages and documents are 0-based; every document has 0.5-aspect Pages. */
class DocumentStripResizeTest {
    @Test
    fun zoomedInANarrowViewportThePanIsBoundedByTheFocusedDocument() {
        // Zoomed 2x: 800-wide Pages and an 80 gap. Document 1 spans 1680..3280.
        val layout = layoutOf(2, 2, 2, viewportWidth = 400f, gap = 40f, zoom = 2f)

        assertRange(1680f, 2880f, panBounds(layout, PagePosition(1, 0)))
    }

    @Test
    fun unzoomedOrWideThePanIsBoundedByTheWholeStrip() {
        // Unzoomed narrow: three 800-wide documents and two 40 gaps make a 2480 strip.
        val unzoomed = layoutOf(2, 2, 2, viewportWidth = 400f, gap = 40f)
        // Zoomed wide: 1000-wide Pages, 2000-wide documents and 80 gaps make a 6160 strip.
        val wide = layoutOf(2, 2, 2, viewportWidth = 1500f, gap = 40f, zoom = 2f)

        assertRange(0f, 2080f, panBounds(unzoomed, PagePosition(1, 0)))
        assertRange(0f, 4660f, panBounds(wide, PagePosition(1, 0)))
    }

    @Test
    fun aZoomedNarrowResizeIsClampedToTheFocusedDocument() {
        val before = layoutOf(2, 2, 2, viewportWidth = 400f, gap = 40f, zoom = 2f)
        val after = layoutOf(2, 2, 2, viewportWidth = 420f, gap = 40f, zoom = 2f)

        // The centre, 1800, is 0.075 into document 1 (1680..3280). After, Pages are 840 wide and
        // document 1 spans 1760..3440, so the centre goes to 1886 and the offset to 1676; that is
        // before document 1, so it is clamped to 1760.
        val result = resize(before, 1600f, after, PagePosition(1, 0))

        assertDocumentPosition(DocumentStripPosition(1760f, PagePosition(1, 0)), result)
    }

    @Test
    fun aZoomedWideResizeIsClampedOnlyToTheStrip() {
        // Pages stay 1000 wide; document 1 spans 2080..4080. The centre, 2650, stays put.
        val before = layoutOf(2, 2, 2, viewportWidth = 1500f, gap = 40f, zoom = 2f)
        val after = layoutOf(2, 2, 2, viewportWidth = 1520f, gap = 40f, zoom = 2f)

        val result = resize(before, 1900f, after, PagePosition(1, 0))

        assertDocumentPosition(DocumentStripPosition(1890f, PagePosition(1, 0)), result)
    }

    @Test
    fun aRotationWithSeveralDocumentsKeepsTheFocusedPagePosition() {
        // Portrait: 400-wide Pages, one fits. Landscape: 200-wide Pages, five fit.
        val portrait = layoutOf(3, 3, viewportWidth = 400f, viewportHeight = 1000f, gap = 40f)
        val landscape = layoutOf(3, 3, viewportWidth = 1000f, viewportHeight = 400f, gap = 40f)
        val focused = PagePosition(1, 1)

        val toLandscape = resize(portrait, placePage(portrait, focused).offset, landscape, focused)
        val back = resize(landscape, toLandscape.offset, portrait, focused)

        // Landscape: Page (1, 1) spans 840..1040; centring it needs 440, clamped to the strip's 240.
        assertDocumentPosition(DocumentStripPosition(240f, focused), toLandscape)
        assertDocumentPosition(placePage(landscape, focused), toLandscape)
        // Portrait: Page (1, 1) starts at 1640.
        assertDocumentPosition(DocumentStripPosition(1640f, focused), back)
    }

    @Test
    fun aCentredPageInALaterDocumentStaysCentredAsPagesGrow() {
        // Pages grow from 300 to 330 wide, three fitting throughout, with a 50 gap.
        val before = layoutOf(3, 3, viewportWidth = 1000f, viewportHeight = 600f, gap = 50f)
        val after = layoutOf(3, 3, viewportWidth = 1000f, viewportHeight = 660f, gap = 50f)
        val centred = placePage(before, PagePosition(1, 0))

        val result = resize(before, centred.offset, after, PagePosition(1, 0))

        // After, document 1 starts at 1040 and its first Page's centre, 1205, is centred.
        assertDocumentPosition(DocumentStripPosition(705f, PagePosition(1, 0)), result)
    }

    private fun assertRange(start: Float, end: Float, actual: ClosedFloatingPointRange<Float>) {
        assertEquals(start, actual.start, TOLERANCE, "start")
        assertEquals(end, actual.endInclusive, TOLERANCE, "end")
    }

    private companion object {
        const val TOLERANCE = 0.01f
    }
}
