package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test

/**
 * Two two-Page documents of 400-wide Pages in a 400 x 1000 viewport with a 40 gap: Pages sit at
 * offsets 0, 400, 840 and 1240. Flings start at 1000 px/s.
 */
class DocumentStripPagingTest {
    private val layout = layoutOf(2, 2, viewportWidth = 400f, gap = 40f)

    private fun settle(offset: Float, focused: PagePosition, velocity: Float = 0f) =
        pageAfterDrag(layout, offset, focused, velocity, flingVelocity = FLING)

    @Test
    fun aDragPastHalfAPageAtADocumentsEndCrossesIntoTheNext() {
        assertDocumentPosition(DocumentStripPosition(840f, PagePosition(1, 0)), settle(610f, PagePosition(0, 1)))
    }

    @Test
    fun aFastReleaseBackFromADocumentsStartCrossesIntoThePrevious() {
        val result = settle(830f, PagePosition(1, 0), velocity = -1500f)

        assertDocumentPosition(DocumentStripPosition(400f, PagePosition(0, 1)), result)
    }

    @Test
    fun aShortDragIntoTheGapReturns() {
        assertDocumentPosition(DocumentStripPosition(400f, PagePosition(0, 1)), settle(580f, PagePosition(0, 1)))
    }

    @Test
    fun aLongDragAcrossDocumentsMovesOnlyOnePage() {
        val result = settle(1500f, PagePosition(0, 1), velocity = 1500f)

        assertDocumentPosition(DocumentStripPosition(840f, PagePosition(1, 0)), result)
    }

    @Test
    fun theStripsEndsStayPut() {
        val last = settle(1300f, PagePosition(1, 1), velocity = 1500f)
        val first = settle(0f, PagePosition(0, 0), velocity = -1500f)

        assertDocumentPosition(DocumentStripPosition(1240f, PagePosition(1, 1)), last)
        assertDocumentPosition(DocumentStripPosition(0f, PagePosition(0, 0)), first)
    }

    private companion object {
        const val FLING = 1000f
    }
}
