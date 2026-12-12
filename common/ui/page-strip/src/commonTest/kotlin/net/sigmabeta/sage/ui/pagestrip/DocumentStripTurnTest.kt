package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pages and documents are 0-based. A page aspect of 0.5 with a viewport 1000 tall gives
 * height-fitted Pages 500 wide; in a viewport 400 wide they fit its width and are 400 wide.
 */
class DocumentStripTurnTest {
    /** Narrow: two two-Page documents, 400-wide Pages, a 40 gap. Pages start at 0, 400, 840, 1240. */
    private val narrow = layoutOf(2, 2, viewportWidth = 400f, gap = 40f)

    @Test
    fun aNarrowForwardTurnFromADocumentsLastPageLandsOnTheNextDocumentsFirst() {
        val result = turn(narrow, offset = 400f, focused = PagePosition(0, 1), direction = TurnDirection.FORWARD)

        assertDocumentPosition(DocumentStripPosition(offset = 840f, focused = PagePosition(1, 0)), result)
    }

    @Test
    fun aNarrowBackwardTurnFromADocumentsFirstPageLandsOnThePreviousDocumentsLast() {
        val result = turn(narrow, offset = 840f, focused = PagePosition(1, 0), direction = TurnDirection.BACKWARD)

        assertDocumentPosition(DocumentStripPosition(offset = 400f, focused = PagePosition(0, 1)), result)
    }

    @Test
    fun aWideForwardTurnWithThreeFittingCentresTheNextDocumentsFirstPage() {
        // 500-wide Pages, a 50 gap: Pages start at 0, 500, 1050, 1550 and 2050. At offset 0 Pages 0
        // and 1 are whole; Page 2 (1050..1550) is cut off by the 1500 edge.
        val layout = layoutOf(2, 3, viewportWidth = 1500f, gap = 50f)

        val result = turn(layout, offset = 0f, focused = PagePosition(0, 0), direction = TurnDirection.FORWARD)

        // Page 2's centre, 1300, is centred: offset 550.
        assertDocumentPosition(DocumentStripPosition(offset = 550f, focused = PagePosition(1, 0)), result)
        assertTrue(layout.isFullyVisible(2, result.offset))
    }

    @Test
    fun aWideForwardTurnWithTwoFittingCentresTheTargetsOwnLeftEdgeAcrossTheGap() {
        // 500-wide Pages, a 50 gap: Pages start at 0, 500, 1050 and 1550.
        val layout = layoutOf(2, 2, viewportWidth = 1000f, gap = 50f)

        val result = turn(layout, offset = 0f, focused = PagePosition(0, 0), direction = TurnDirection.FORWARD)

        // Page 2's left edge, 1050, is centred, so it is whole on the right half.
        assertDocumentPosition(DocumentStripPosition(offset = 550f, focused = PagePosition(1, 0)), result)
        assertTrue(layout.isFullyVisible(2, result.offset))
    }

    @Test
    fun aWideBackwardTurnWithTwoFittingCentresTheTargetsOwnRightEdgeAcrossTheGap() {
        val layout = layoutOf(2, 2, viewportWidth = 1000f, gap = 50f)

        // At 1050 Pages 2 and 3 are whole; Page 1 (500..1000) is not.
        val result = turn(layout, offset = 1050f, focused = PagePosition(1, 1), direction = TurnDirection.BACKWARD)

        // Page 1's right edge, 1000, is centred.
        assertDocumentPosition(DocumentStripPosition(offset = 500f, focused = PagePosition(0, 1)), result)
        assertTrue(layout.isFullyVisible(1, result.offset))
    }

    @Test
    fun turnsPastTheStripsEndsLeaveThePositionUnchanged() {
        val last = DocumentStripPosition(offset = 1240f, focused = PagePosition(1, 1))
        val first = DocumentStripPosition(offset = 0f, focused = PagePosition(0, 0))

        assertDocumentPosition(last, turn(narrow, last.offset, last.focused, TurnDirection.FORWARD))
        assertDocumentPosition(first, turn(narrow, first.offset, first.focused, TurnDirection.BACKWARD))
        assertFalse(canTurn(narrow, last.offset, last.focused, TurnDirection.FORWARD))
        assertFalse(canTurn(narrow, first.offset, first.focused, TurnDirection.BACKWARD))
        assertTrue(canTurn(narrow, 400f, PagePosition(0, 1), TurnDirection.FORWARD))
    }

    @Test
    fun oneDocumentToTheNextTurnsThroughOnePageDocuments() {
        // Three one-Page documents, 400 wide, a 40 gap: they start at 0, 440 and 880.
        val layout = layoutOf(1, 1, 1, viewportWidth = 400f, gap = 40f)

        val second = turn(layout, 0f, PagePosition(0, 0), TurnDirection.FORWARD)
        val third = turn(layout, second.offset, second.focused, TurnDirection.FORWARD)

        assertDocumentPosition(DocumentStripPosition(440f, PagePosition(1, 0)), second)
        assertDocumentPosition(DocumentStripPosition(880f, PagePosition(2, 0)), third)
        assertFalse(canTurn(layout, third.offset, third.focused, TurnDirection.FORWARD))
        assertTrue(canTurn(layout, third.offset, third.focused, TurnDirection.BACKWARD))
    }

    @Test
    fun aTurnBetweenDocumentsWithDifferentAspectsUsesEachDocumentsOwnRule() {
        // In 800 x 1000, document 0's Page is 500 wide (wide), document 1's square Page 800 (narrow).
        val layout = DocumentStripLayout(
            documents = listOf(StripDocumentShape(1, 0.5f), StripDocumentShape(1, 1f)),
            viewportWidth = 800f,
            viewportHeight = 1000f,
        )

        val forward = turn(layout, 0f, PagePosition(0, 0), TurnDirection.FORWARD)
        val backward = turn(layout, forward.offset, forward.focused, TurnDirection.BACKWARD)

        // Page 1 (500..1300) is centred at 900; then Page 0 would be centred at 250, clamped to 0.
        assertDocumentPosition(DocumentStripPosition(500f, PagePosition(1, 0)), forward)
        assertDocumentPosition(DocumentStripPosition(0f, PagePosition(0, 0)), backward)
    }

    @Test
    fun placePageCentresAPageInALaterDocumentAndClampsItsPosition() {
        assertDocumentPosition(DocumentStripPosition(1240f, PagePosition(1, 1)), placePage(narrow, PagePosition(1, 1)))
        assertDocumentPosition(DocumentStripPosition(1240f, PagePosition(1, 1)), placePage(narrow, PagePosition(1, 9)))
        assertDocumentPosition(DocumentStripPosition(1240f, PagePosition(1, 1)), placePage(narrow, PagePosition(5, 1)))
        assertDocumentPosition(DocumentStripPosition(0f, PagePosition(0, 0)), placePage(narrow, PagePosition(-1, -1)))
    }
}

/** A strip of documents with 0.5-aspect Pages in a viewport 1000 tall, one per page count. */
internal fun layoutOf(
    vararg pageCounts: Int,
    viewportWidth: Float,
    gap: Float,
    zoom: Float = 1f,
    viewportHeight: Float = 1000f,
) = DocumentStripLayout(
    documents = pageCounts.map { StripDocumentShape(it, 0.5f) },
    viewportWidth = viewportWidth,
    viewportHeight = viewportHeight,
    zoom = zoom,
    gap = gap,
)

internal fun assertDocumentPosition(expected: DocumentStripPosition, actual: DocumentStripPosition) {
    assertEquals(expected.focused, actual.focused, "focused page")
    assertEquals(expected.offset, actual.offset, DOCUMENT_OFFSET_TOLERANCE, "offset")
}

private const val DOCUMENT_OFFSET_TOLERANCE = 0.01f
