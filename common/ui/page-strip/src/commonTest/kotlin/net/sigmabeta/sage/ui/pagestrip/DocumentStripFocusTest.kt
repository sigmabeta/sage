package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test
import kotlin.test.assertEquals

/** Two two-Page documents of 500-wide Pages with a 50 gap: Pages start at 0, 500, 1050 and 1550. */
class DocumentStripFocusTest {
    private val layout = layoutOf(2, 2, viewportWidth = 1000f, gap = 50f)

    @Test
    fun scrollingForwardFocusesTheNextDocumentsFirstPageOnceItIsWhole() {
        // The viewport moves to 600..1600: Page 2 (1050..1550) becomes whole.
        val focus = focusAfterScroll(layout, previousOffset = 0f, newOffset = 600f, focused = PagePosition(0, 0))

        assertEquals(PagePosition(1, 0), focus)
    }

    @Test
    fun scrollingBackwardFocusesThePreviousDocumentsLastPageOnceItIsWhole() {
        // The viewport moves to 450..1450: Page 1 (500..1000) becomes whole, Page 2 is cut off.
        val focus = focusAfterScroll(layout, previousOffset = 1050f, newOffset = 450f, focused = PagePosition(1, 1))

        assertEquals(PagePosition(0, 1), focus)
    }

    @Test
    fun aScrollWithTheNextPageStillCutOffByTheGapKeepsTheFocus() {
        // The viewport moves to 500..1500: Page 2 ends at 1550, so nothing new is whole.
        val focus = focusAfterScroll(layout, previousOffset = 0f, newOffset = 500f, focused = PagePosition(0, 0))

        assertEquals(PagePosition(0, 0), focus)
    }

    @Test
    fun zoomedTheFocusIsThePageUnderTheCentreOnEitherSideOfTheGap() {
        // Zoomed 2x: 1000-wide Pages, a 100 gap; document 1 starts at 2100, the gap's middle is 2050.
        val zoomed = layout.copy(zoom = 2f)

        assertEquals(PagePosition(1, 0), focusAfterScroll(zoomed, 1500f, 1700f, PagePosition(0, 1)))
        assertEquals(PagePosition(0, 1), focusAfterScroll(zoomed, 1500f, 1530f, PagePosition(0, 1)))
    }

    @Test
    fun aScrollAlongALongUnevenStripFocusesAsAScanOfEveryPageWould() {
        val documents = List(LONG_STRIP) {
            StripDocumentShape(pageCount = 1 + it % 4, pageAspect = 0.4f + (it % 3) * 0.3f)
        }
        // Wide enough for several Pages, so scrolls reveal more than one.
        val layout = DocumentStripLayout(documents, viewportWidth = 1500f, viewportHeight = 1000f, gap = 40f)
        val focused = PagePosition(0, 0)
        val end = layout.offsetBounds().endInclusive
        val steps = listOf(-700f, -310f, -45f, -1f, 1f, 45f, 310f, 700f)

        var offset = 0f
        while (offset <= end) {
            steps.forEach { step ->
                val next = (offset + step).coerceIn(0f, end)
                assertEquals(scanned(layout, offset, next, focused), focusAfterScroll(layout, offset, next, focused))
            }
            offset += SWEEP_STEP
        }
    }

    /** [focusAfterScroll] unzoomed, by checking every Page of the strip. */
    private fun scanned(layout: DocumentStripLayout, from: Float, to: Float, focused: PagePosition): PagePosition {
        val revealed = (0 until layout.pageCount).filter {
            layout.isFullyVisible(it, to) && !layout.isFullyVisible(it, from)
        }
        return when {
            revealed.isEmpty() -> focused
            to > from -> layout.positionOf(revealed.last())
            else -> layout.positionOf(revealed.first())
        }
    }

    private companion object {
        const val LONG_STRIP = 120
        const val SWEEP_STEP = 97f
    }
}
