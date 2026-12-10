package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test

/** Five 400-wide Pages in a 400 x 1000 viewport; Page 2 sits at offset 800. Flings start at 1000 px/s. */
class PageStripPagingTest {
    private val layout = PageStripLayout(pageCount = 5, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)

    private fun settle(offset: Float, velocity: Float = 0f, focusedPage: Int = 2) =
        pageAfterDrag(layout, offset, focusedPage, velocity, flingVelocity = FLING)

    @Test
    fun aShortSlowDragReturns() {
        assertPosition(StripPosition(offset = 800f, focusedPage = 2), settle(offset = 950f, velocity = 300f))
        assertPosition(StripPosition(offset = 800f, focusedPage = 2), settle(offset = 650f, velocity = -300f))
    }

    @Test
    fun aDragPastHalfAPageTurns() {
        assertPosition(StripPosition(offset = 1200f, focusedPage = 3), settle(offset = 1010f))
        assertPosition(StripPosition(offset = 400f, focusedPage = 1), settle(offset = 590f))
    }

    @Test
    fun aFastReleaseTurnsWhateverTheDistance() {
        assertPosition(StripPosition(offset = 1200f, focusedPage = 3), settle(offset = 820f, velocity = 1500f))
        assertPosition(StripPosition(offset = 400f, focusedPage = 1), settle(offset = 780f, velocity = -1500f))
    }

    @Test
    fun aFastReleaseTheOtherWayOverridesTheDistance() {
        // Dragged past half a Page forward, then flicked back.
        assertPosition(StripPosition(offset = 400f, focusedPage = 1), settle(offset = 1050f, velocity = -1500f))
    }

    @Test
    fun aDragOfMoreThanAPageTurnsOnlyOnce() {
        assertPosition(StripPosition(offset = 1200f, focusedPage = 3), settle(offset = 1500f, velocity = 1500f))
    }

    @Test
    fun theEndsOfTheSheetStayPut() {
        val last = settle(offset = 1600f, velocity = 1500f, focusedPage = 4)
        val first = settle(offset = 0f, velocity = -1500f, focusedPage = 0)

        assertPosition(StripPosition(offset = 1600f, focusedPage = 4), last)
        assertPosition(StripPosition(offset = 0f, focusedPage = 0), first)
    }

    private companion object {
        const val FLING = 1000f
    }
}
