package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PositionTest {
    private val screen = Bounds(0, 0, 1000, 1000)
    private val labels = listOf(label("b", 110, 250), label("a", 100, 200))

    @Test
    fun positionIsOffsetFromOriginAndSorted() {
        val position = positionOf(Bounds(100, 100, 1000, 1000), ScrollerKind.VERTICAL, labels)
        assertEquals(listOf("a@0,100", "b@10,150"), position)
    }

    @Test
    fun equalPositionsReturn() {
        val start = positionOf(screen, ScrollerKind.VERTICAL, labels)
        assertEquals(0 to 0, returnShift(start, start))
        checkReturned("the list", start, positionOf(screen, ScrollerKind.VERTICAL, labels), "after cycle 1")
    }

    @Test
    fun movedPositionFailsNamingTheDifference() {
        val start = positionOf(screen, ScrollerKind.VERTICAL, labels)
        val now = positionOf(screen, ScrollerKind.VERTICAL, listOf(label("a", 100, 204), label("b", 110, 250)))
        val failure = assertFailsWith<IllegalStateException> { checkReturned("the list", start, now, "after cycle 2") }
        assertTrue("the list did not return" in failure.message.orEmpty())
        assertTrue("a@100,204" in failure.message.orEmpty())
        assertTrue("a@100,200" in failure.message.orEmpty())
    }

    @Test
    fun emptyScrollerCannotBeLocated() {
        assertFailsWith<IllegalStateException> { positionOf(screen, ScrollerKind.VERTICAL, emptyList()) }
    }

    // A detail list whose bottom sits above a tab bar. After the return stroke a node composed below
    // the list was read with its unclipped bounds, which miss the list entirely.
    private val detailList = Bounds(0, 395, 1440, 2624)
    private val detailLabels = listOf(
        Label("Maryellen Good", Bounds(56, 451, 1384, 2222)),
        Label("Add to favorites", Bounds(182, 2278, 595, 2362)),
        Label("In Suspendisse Sodales", Bounds(182, 2474, 795, 2558)),
    )

    @Test
    fun aLabelOutsideTheScrollerIsIgnored() {
        val start = positionOf(detailList, ScrollerKind.VERTICAL, detailLabels)
        val now = positionOf(
            detailList,
            ScrollerKind.VERTICAL,
            detailLabels + Label("Quis Eget", Bounds(182, 2670, 400, 2754)),
        )
        assertEquals(start, now)
        checkReturned("the list", start, now, "after cycle 1 of 1")
    }

    @Test
    fun aLabelCutOffAtAnEndOfTheScrollerIsIgnored() {
        val start = positionOf(detailList, ScrollerKind.VERTICAL, detailLabels)
        val now = positionOf(
            detailList,
            ScrollerKind.VERTICAL,
            detailLabels + Label("Quis Eget", Bounds(182, 2590, 400, 2624)) + Label("Top", Bounds(56, 395, 400, 420)),
        )
        checkReturned("the list", start, now, "after cycle 1 of 1")
    }

    // Home's image row, settled: each card carries its title as a description and again as a
    // caption, so each title appears twice. The last card runs off the row's right end.
    private val row = Bounds(0, 1462, 1080, 2022)
    private fun rowLabels(dx: Int = 0) = listOf(
        Label("Sit Consectetur", Bounds(42 + dx, 1462, 462 + dx, 2022)),
        Label("Sit Consectetur", Bounds(63 + dx, 1948, 441 + dx, 2001)),
        Label("Facilisis Sit Ipsum Consectetur", Bounds(483 + dx, 1462, 903 + dx, 2022)),
        Label("Facilisis Sit Ipsum Consectetur", Bounds(504 + dx, 1895, 882 + dx, 2001)),
        Label("Ligula Facilisis Ipsum Sit", Bounds(924 + dx, 1462, 1080, 2022)),
        Label("Ligula Facilisis Ipsum Sit", Bounds(945 + dx, 1895, 1080, 2001)),
    )

    @Test
    fun duplicateLabelsOfOneItemReturn() {
        val start = positionOf(row, ScrollerKind.HORIZONTAL, rowLabels())
        assertEquals(
            listOf(
                "Facilisis Sit Ipsum Consectetur@483,0",
                "Facilisis Sit Ipsum Consectetur@504,433",
                "Sit Consectetur@42,0",
                "Sit Consectetur@63,486",
            ),
            start,
        )
        val now = positionOf(row, ScrollerKind.HORIZONTAL, rowLabels())
        checkReturned("Home's image row", start, now, "after cycle 1 of 3")
    }

    @Test
    fun aMixedFrameCaptureKeepsNoLabelOutsideTheRow() {
        // The row's bounds already moved by the stroke; its cards still at their place before it.
        val stale = listOf(
            Label("Sit Consectetur", Bounds(42, 1998, 462, 2558)),
            Label("Facilisis Sit Ipsum Consectetur", Bounds(483, 1998, 903, 2558)),
        )
        assertEquals(emptyList(), positionOf(row, ScrollerKind.HORIZONTAL, stale))
    }

    @Test
    fun anEmptyStartHasNothingToCompare() {
        val belowTheList = Label("Quis Eget", Bounds(182, 2670, 400, 2754))
        val start = positionOf(detailList, ScrollerKind.VERTICAL, listOf(belowTheList))
        assertEquals(emptyList(), start)
        assertNull(returnShift(start, listOf("Quis Eget@182,2275")))
        checkReturned("the list", start, listOf("Quis Eget@182,2275"), "after cycle 1 of 1")
    }

    // A Fire tablet (600x1024): the content scroller ends where the navigation bar starts. At the
    // start a row's subtitle at y 976 was absent from the accessibility tree; after a cycle the app's
    // content sat 1 px higher, the subtitle read 975 and was there.
    private val fireScroller = Bounds(80, 88, 600, 1024)
    private val fireScrollerAfterCycle = Bounds(80, 87, 600, 1024)
    private val fireNavBar = Bounds(0, 976, 600, 1024)
    private fun fireRows(shift: Int) = listOf(
        Label("Exie Kelly", Bounds(100, 700 + shift, 300, 720 + shift)),
        Label("Kai Wells", Bounds(100, 800 + shift, 300, 820 + shift)),
    )

    @Test
    fun aLabelOnePixelUnderASystemWindowIsNotWhole() {
        val under = Label("Exie Kelly", Bounds(100, 974, 300, 977))
        val position = positionOf(screen, ScrollerKind.VERTICAL, listOf(under), listOf(fireNavBar))
        assertEquals(emptyList(), position)
    }

    @Test
    fun aLabelTouchingASystemWindowEdgeIsWhole() {
        val touching = Label("Exie Kelly", Bounds(100, 956, 300, 976))
        val position = positionOf(screen, ScrollerKind.VERTICAL, listOf(touching), listOf(fireNavBar))
        assertEquals(listOf("Exie Kelly@100,956"), position)
    }

    @Test
    fun aSystemWindowOutsideTheViewportChangesNothing() {
        val offScreen = listOf(Bounds(1000, 1000, 1200, 1200))
        assertEquals(
            positionOf(screen, ScrollerKind.VERTICAL, labels),
            positionOf(screen, ScrollerKind.VERTICAL, labels, offScreen),
        )
    }

    @Test
    fun aSystemWindowCoveringTheViewportIsIgnored() {
        val shade = listOf(Bounds(0, 0, 1000, 1000))
        assertEquals(
            positionOf(screen, ScrollerKind.VERTICAL, labels),
            positionOf(screen, ScrollerKind.VERTICAL, labels, shade),
        )
    }

    @Test
    fun theFireTabletNavBarNoLongerFlipsALabel() {
        val afterCycle = fireRows(shift = -1) + Label("Exie Kelly", Bounds(332, 975, 500, 991))
        // Without the nav bar the subtitle alone makes the two readings disagree.
        assertNotEquals(
            positionOf(fireScroller, ScrollerKind.VERTICAL, fireRows(shift = 0)),
            positionOf(fireScrollerAfterCycle, ScrollerKind.VERTICAL, afterCycle),
        )
        val start = positionOf(fireScroller, ScrollerKind.VERTICAL, fireRows(shift = 0), listOf(fireNavBar))
        val now = positionOf(fireScrollerAfterCycle, ScrollerKind.VERTICAL, afterCycle, listOf(fireNavBar))
        assertEquals(listOf("Exie Kelly@20,612", "Kai Wells@20,712"), start)
        checkReturned("the list", start, now, "after cycle 1 of 3")
    }

    @Test
    fun aRowThatDidNotReturnStillFails() {
        val start = positionOf(row, ScrollerKind.HORIZONTAL, rowLabels())
        val now = positionOf(row, ScrollerKind.HORIZONTAL, rowLabels(dx = -21))
        val failure = assertFailsWith<IllegalStateException> {
            checkReturned("Home's image row", start, now, "after cycle 1 of 3")
        }
        val message = failure.message.orEmpty()
        assertTrue(message.startsWith("Home's image row did not return to where it started after cycle 1 of 3: "))
        assertTrue("Sit Consectetur@42,0" in message)
        assertTrue("Sit Consectetur@21,0" in message)
    }

    // A vertical game list on a phone, read before and after one cycle: the same six labels, every
    // one 1 px higher. A fractional scroll offset rounded to whole pixels in the layout costs that,
    // and the pass still scrolls the same content from the same place.
    private val gamesStart = listOf(
        "Belfenla Heroes@60,60",
        "Belfenla Heroes@90,828",
        "Belfensol Skies@735,60",
        "Belfensol Skies@765,828",
        "Belgor Frontier@60,950",
        "Belgor Frontier@90,1718",
    )
    private val gamesNow = listOf(
        "Belfenla Heroes@60,59",
        "Belfenla Heroes@90,827",
        "Belfensol Skies@735,59",
        "Belfensol Skies@765,827",
        "Belgor Frontier@60,949",
        "Belgor Frontier@90,1717",
    )

    @Test
    fun everyLabelOnePixelHigherReturns() {
        assertEquals(0 to -1, returnShift(gamesStart, gamesNow))
        checkReturned("the games list", gamesStart, gamesNow, "after cycle 1 of 3")
    }

    @Test
    fun aUniformOnePixelShiftReturns() {
        val start = listOf("a@10,20", "b@30,40")
        val now = listOf("a@11,20", "b@31,40")
        assertEquals(1 to 0, returnShift(start, now))
        checkReturned("the list", start, now, "after cycle 1 of 2")
    }

    @Test
    fun aDiagonalOnePixelShiftReturns() {
        val start = listOf("a@10,20", "b@30,40")
        val now = listOf("a@9,19", "b@29,39")
        assertEquals(-1 to -1, returnShift(start, now))
        checkReturned("the list", start, now, "after cycle 1 of 2")
    }

    @Test
    fun aUniformTwoPixelShiftFails() {
        val start = listOf("a@10,20", "b@30,40")
        val now = listOf("a@10,22", "b@30,42")
        assertNull(returnShift(start, now))
        val failure = assertFailsWith<IllegalStateException> {
            checkReturned("the list", start, now, "after cycle 2 of 3")
        }
        assertTrue(
            failure.message.orEmpty()
                .startsWith("the list did not return to where it started after cycle 2 of 3: "),
        )
    }

    @Test
    fun aNonUniformOnePixelShiftFails() {
        val start = listOf("a@10,20", "b@30,40")
        val now = listOf("a@10,20", "b@30,41")
        assertNull(returnShift(start, now))
        assertFailsWith<IllegalStateException> { checkReturned("the list", start, now, "after cycle 1 of 3") }
    }

    @Test
    fun aLabelAddedWithAOnePixelShiftFails() {
        val start = listOf("a@10,20", "b@30,40")
        val now = listOf("a@10,19", "b@30,39", "c@50,59")
        assertNull(returnShift(start, now))
        assertFailsWith<IllegalStateException> { checkReturned("the list", start, now, "after cycle 1 of 3") }
    }

    @Test
    fun aLabelDroppedWithAOnePixelShiftFails() {
        val start = listOf("a@10,20", "b@30,40")
        val now = listOf("a@10,19")
        assertNull(returnShift(start, now))
        assertFailsWith<IllegalStateException> { checkReturned("the list", start, now, "after cycle 1 of 3") }
    }

    @Test
    fun duplicateTextsPairByOffsetUnderAOnePixelShift() {
        // Sorting as text puts 10 before 9, so the two entries swap list positions once the offsets
        // move: pairing them by place would read a 0 and a 2 px shift.
        val start = listOf("Row@10,0", "Row@9,0")
        val now = listOf("Row@10,0", "Row@11,0")
        assertEquals(1 to 0, returnShift(start, now))
        checkReturned("the list", start, now, "after cycle 1 of 1")
    }

    @Test
    fun aTextContainingAtParses() {
        val start = listOf("a@b@10,20", "c@30,40")
        val now = listOf("a@b@11,20", "c@31,40")
        assertEquals(1 to 0, returnShift(start, now))
        checkReturned("the list", start, now, "after cycle 1 of 2")
    }

    // A portrait page strip: each page exactly spans the strip along its axis.
    private val pageStrip = Bounds(0, 0, 1080, 2400)

    @Test
    fun aPageThatExactlyFillsTheStripCounts() {
        val page1 = Label("page 1", Bounds(0, 501, 1080, 1899))
        assertEquals(listOf("page 1@0,501"), positionOf(pageStrip, ScrollerKind.HORIZONTAL, listOf(page1)))
    }

    @Test
    fun aPageClippedAtOneEndIsIgnored() {
        val clippedLeft = Label("page 1", Bounds(0, 501, 700, 1899))
        val clippedRight = Label("page 1", Bounds(380, 501, 1080, 1899))
        assertEquals(emptyList(), positionOf(pageStrip, ScrollerKind.HORIZONTAL, listOf(clippedLeft)))
        assertEquals(emptyList(), positionOf(pageStrip, ScrollerKind.HORIZONTAL, listOf(clippedRight)))
    }

    @Test
    fun anOffScreenPageIsIgnored() {
        val page3 = Label("page 3", Bounds(1080, 501, 2160, 1899))
        assertEquals(emptyList(), positionOf(pageStrip, ScrollerKind.HORIZONTAL, listOf(page3)))
    }

    @Test
    fun aPageStripThatDidNotReturnStillFails() {
        val start = positionOf(pageStrip, ScrollerKind.HORIZONTAL, listOf(Label("page 1", Bounds(0, 501, 1080, 1899))))
        val now = positionOf(
            pageStrip,
            ScrollerKind.HORIZONTAL,
            listOf(Label("page 1", Bounds(0, 501, 700, 1899)), Label("page 2", Bounds(700, 501, 1080, 1899))),
        )
        assertFailsWith<IllegalStateException> { checkReturned("the page strip", start, now, "after cycle 1 of 2") }
    }

    @Test
    fun anItemExactlyAsTallAsTheListCounts() {
        val item = Label("Maryellen Good", Bounds(56, 395, 1384, 2624))
        assertEquals(listOf("Maryellen Good@56,0"), positionOf(detailList, ScrollerKind.VERTICAL, listOf(item)))
    }

    private fun label(text: String, left: Int, top: Int) = Label(text, Bounds(left, top, left + 50, top + 20))
}
