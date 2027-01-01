package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The document strip over flat-colour fake documents of portrait Pages: crossing documents by
 * Turns, keys and drags, zoomed pans, the window of open documents, placeholders, documents opening
 * with another shape than their hints, changes to the list, resizes and the semantics. The narrow
 * viewport is 300 x 500 (one Page fills it); the wide one is 800 x 300 (three Pages fit).
 */
@OptIn(ExperimentalTestApi::class)
class DocumentStripUiTest {
    private val three = listOf(document(1), document(2), document(3))

    @Test
    fun `a forward turn on a document's last page lands on the next document's first`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 2)

        press(Key.DirectionRight)

        assertEquals(StripFocus(2L, 0), strip.state.focused)
        assertTrue(isFullyVisible(2L, 0), "document 2's first page is fully visible")
        assertEquals(listOf(StripFocus(2L, 0)), strip.focusChanges.toList())
    }

    @Test
    fun `a backward turn on a document's first page lands on the previous document's last`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0)

        press(Key.PageUp)

        assertEquals(StripFocus(1L, 2), strip.state.focused)
        assertTrue(isFullyVisible(1L, 2), "document 1's last page is fully visible")
    }

    @Test
    fun `wide, a turn crosses the gap onto the next document`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 1, width = 800.dp, height = 300.dp)

        repeat(2) { press(Key.DirectionRight) }

        assertEquals(2L, strip.state.focused?.key)
        assertTrue(isFullyVisible(strip.state.focused!!.key, strip.state.focused!!.page), "the focus is whole")
    }

    @Test
    fun `the strip's ends stop turns`() = runComposeUiTest {
        val atStart = showDocumentStrip(three, initialKey = 1L, initialPage = 0)

        assertFalse(atStart.state.canTurnBackward)
        assertTrue(atStart.state.canTurnForward)
    }

    @Test
    fun `the last document's last page cannot turn forward`() = runComposeUiTest {
        val atEnd = showDocumentStrip(three, initialKey = 3L, initialPage = 2)

        assertFalse(atEnd.state.canTurnForward)
        press(Key.DirectionRight)
        assertEquals(StripFocus(3L, 2), atEnd.state.focused)
    }

    @Test
    fun `paging, one drag crosses into the next document`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 2)

        drag(startX = 100.dp, endX = -100.dp, durationMillis = SLOW_DRAG_MS)

        assertEquals(StripFocus(2L, 0), strip.state.focused)
        assertTrue(distanceFromCentre(2L, 0) < 1.dp, "document 2's first page is in place")
        assertEquals(listOf(StripFocus(2L, 0)), strip.focusChanges.toList())
    }

    @Test
    fun `paging, one drag back crosses into the previous document's last page`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0)

        drag(startX = -100.dp, endX = 100.dp, durationMillis = SLOW_DRAG_MS)

        assertEquals(StripFocus(1L, 2), strip.state.focused)
        assertTrue(distanceFromCentre(1L, 2) < 1.dp, "document 1's last page is in place")
    }

    @Test
    fun `paging, a short drag into the gap springs back`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 2)

        // 50 pixels: past the 16-pixel gap and into document 2, but short of half a Page.
        drag(startX = 25.dp, endX = -25.dp, durationMillis = SLOW_DRAG_MS)

        assertEquals(StripFocus(1L, 2), strip.state.focused)
        assertTrue(distanceFromCentre(1L, 2) < 1.dp, "document 1's last page is back in place")
        assertEquals(emptyList(), strip.focusChanges.toList())
    }

    @Test
    fun `zoomed in a narrow viewport, a pan stops at the focused document's edge`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 2)
        zoomIn(strip, 2f)
        assertTrue(strip.state.isZoomed)

        repeat(PANS) {
            onNodeWithTag(VIEWPORT).performTouchInput {
                swipe(Offset(centerX + px(120.dp), centerY), Offset(centerX - px(120.dp), centerY), SLOW_DRAG_MS)
            }
            mainClock.advanceTimeBy(TAP_SETTLE_MS)
            waitForIdle()
        }

        val viewport = viewportBounds()
        assertTrue(pageBounds(2L, 0).left >= viewport.right - 1.dp, "document 2 stays off screen")
        assertEquals(1L, strip.state.focused?.key)
    }

    @Test
    fun `zoomed in a narrow viewport, a scroll stops at the focused document's start`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0)
        zoomIn(strip, 2f)

        scroller().performSemanticsAction(SemanticsActions.ScrollBy) { assertTrue(it(-5000f, 0f)) }
        waitForIdle()

        val viewport = viewportBounds()
        assertTrue(pageBounds(2L, 0).left >= viewport.left - 1.dp, "document 2's start stays at the left edge")
        assertEquals(2L, strip.state.focused?.key)
    }

    @Test
    fun `zoomed and wide, a scroll pans across the gap`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 0, width = 800.dp, height = 300.dp)
        zoomIn(strip, 2f)

        scroller().performSemanticsAction(SemanticsActions.ScrollBy) { assertTrue(it(2000f, 0f)) }
        waitForIdle()

        val viewport = viewportBounds()
        assertTrue(pageBounds(2L, 0).left < viewport.right, "document 2 has come on screen")
        assertTrue(strip.state.isZoomed)
    }

    @Test
    fun `a turn while zoomed only resets the zoom`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 2)
        zoomIn(strip, 2f)
        strip.focusChanges.clear()

        press(Key.DirectionRight)

        assertFalse(strip.state.isZoomed)
        assertEquals(StripFocus(1L, 2), strip.state.focused)
        assertTrue(isFullyVisible(1L, 2), "document 1's last page is whole")
        assertEquals(emptyList(), strip.focusChanges.toList())
    }

    @Test
    fun `after a zoom is reset a turn crosses documents again`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 2)
        zoomIn(strip, 2f)
        press(Key.DirectionRight)

        press(Key.DirectionRight)

        assertEquals(StripFocus(2L, 0), strip.state.focused)
        assertTrue(isFullyVisible(2L, 0), "document 2's first page is fully visible")
    }

    @Test
    fun `only the focused document, its neighbours and the visible ones are open`() = runComposeUiTest {
        val ten = (0L until 10L).map { document(it, pages = 1) }
        val source = FakeSource { FlatColourDecoder(pageCount = 1) }
        val strip = showDocumentStrip(ten, initialKey = 0L, initialPage = 0, source = source)

        assertEquals(setOf(0L, 1L), source.openNow.toSet())

        repeat(9) { press(Key.DirectionRight) }

        assertEquals(StripFocus(9L, 0), strip.state.focused)
        // The window, and the two documents that left it last.
        assertEquals(setOf(6L, 7L, 8L, 9L), source.openNow.toSet())
        assertTrue(source.mostOpen <= 5, "at most five open at once, was ${source.mostOpen}")
        assertTrue(source.closed.containsAll((0L..5L).toList()), "the early documents closed: ${source.closed}")
        assertEquals(source.opened.size - source.openNow.size, source.closed.size)
    }

    @Test
    fun `wide, every document on screen is open`() = runComposeUiTest {
        val ten = (0L until 10L).map { document(it, pages = 1) }
        val source = FakeSource { FlatColourDecoder(pageCount = 1) }
        showDocumentStrip(ten, initialKey = 0L, initialPage = 0, source = source, width = 800.dp, height = 300.dp)

        // Pages 231 wide with 16 between: the first four documents reach into an 800-wide viewport.
        assertEquals(setOf(0L, 1L, 2L, 3L), source.openNow.toSet())
    }

    @Test
    fun `leaving the strip closes every document`() = runComposeUiTest {
        val source = FakeSource()
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0, source = source)
        assertEquals(3, source.openNow.size)

        strip.documents = emptyList()
        waitForIdle()

        assertEquals(emptyList(), source.openNow)
        assertEquals(source.opened.sorted(), source.closed.sorted())
    }

    @Test
    fun `a document whose open throws an Error shows the placeholder, and the others still open`() = runComposeUiTest {
        val source = FakeSource().apply {
            failing += 2L
            failure = { OutOfMemoryError("document $it is too large") }
        }
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 2, source = source)

        assertIs<OutOfMemoryError>(assertIs<DecoderState.Failed>(strip.placeholders[2L]).cause)
        assertTrue(isFullyVisible(key = 1L, page = 2))
    }

    @Test
    fun `a document that fails to open shows the placeholder with the failure, and retry opens it`() =
        runComposeUiTest {
            val source = FakeSource().apply { failing += 2L }
            val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0, source = source)

            val failed = assertIs<DecoderState.Failed>(strip.placeholders[2L])
            val placeholder = onNodeWithTag(placeholderTag(2L)).getUnclippedBoundsInRoot()
            assertTrue(abs(placeholder.left - viewportBounds().left) < 1.dp, "the placeholder fills document 2's place")
            onAllNodesWithContentDescription(describe(2L, 0)).assertCountEquals(0)

            source.failing -= 2L
            failed.retry()
            waitForIdle()

            assertEquals(2, source.attempts.count { it == 2L })
            assertTrue(2L in source.openNow)
            onNodeWithTag(placeholderTag(2L)).assertDoesNotExist()
            assertTrue(isFullyVisible(2L, 0), "document 2's first page is in place")
        }

    @Test
    fun `a document still opening shows the placeholder as loading`() = runComposeUiTest {
        val source = FakeSource().apply { hold(3L) }
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0, source = source)

        assertEquals(DecoderState.Loading, strip.placeholders[3L])
        onNodeWithTag(placeholderTag(3L)).assertExists()
    }

    @Test
    fun `a page count arriving after the hint keeps the focused page in place`() = runComposeUiTest {
        val source = FakeSource { id -> FlatColourDecoder(pageCount = if (id == 1L) 5 else 3) }.apply { hold(1L) }
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 1, source = source)
        assertTrue(distanceFromCentre(2L, 1) < 1.dp)

        source.release(1L)
        waitForIdle()

        onAllNodesWithContentDescription(describe(1L, 4)).assertCountEquals(1)
        assertEquals(StripFocus(2L, 1), strip.state.focused)
        assertTrue(distanceFromCentre(2L, 1) < 1.dp, "document 2's second page stayed in the centre")
        assertEquals(emptyList(), strip.focusChanges.toList())
    }

    @Test
    fun `a document's page count is its hint until it opens, then the real one`() = runComposeUiTest {
        val source = FakeSource { FlatColourDecoder(pageCount = 5) }.apply { hold(1L) }
        val strip = showDocumentStrip(listOf(document(1), document(2)), 2L, initialPage = 0, source = source)
        assertEquals(3, strip.state.pageCountOf(1L))
        assertEquals(5, strip.state.pageCountOf(2L))
        assertEquals(null, strip.state.pageCountOf(3L))

        source.release(1L)
        waitForIdle()

        assertEquals(5, strip.state.pageCountOf(1L))
    }

    @Test
    fun `wide, a real aspect arriving after the hint keeps the focused page in place`() = runComposeUiTest {
        val source = FakeSource { id ->
            // Document 1 turns out to have landscape Pages.
            if (id == 1L) FlatColourDecoder(3, pageWidth = 2600, pageHeight = 2000) else FlatColourDecoder(3)
        }.apply { hold(1L) }
        val strip = showDocumentStrip(three, 2L, initialPage = 1, source = source, width = 800.dp, height = 300.dp)
        scrollOffCentre()
        val focused = strip.state.focused!!
        val before = centreOnScreen(focused.key, focused.page)

        source.release(1L)
        waitForIdle()

        assertEquals(focused, strip.state.focused)
        assertTrue(abs(centreOnScreen(focused.key, focused.page) - before) < 1.dp, "the focused page stayed put")
    }

    @Test
    fun `wide, removing a document before the focused one keeps the focus where it is`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 1, width = 800.dp, height = 300.dp)
        scrollOffCentre()
        val focused = strip.state.focused!!
        val before = centreOnScreen(focused.key, focused.page)

        strip.documents = listOf(document(2), document(3))
        waitForIdle()

        assertEquals(focused, strip.state.focused)
        assertTrue(abs(centreOnScreen(focused.key, focused.page) - before) < 1.dp, "the focused page stayed put")
    }

    /** Scrolls a wide strip by part of a Page, so the Focused page is not where a Turn would place it. */
    private fun ComposeUiTest.scrollOffCentre() {
        scroller().performSemanticsAction(SemanticsActions.ScrollBy) { assertTrue(it(px(OFF_CENTRE_DP.dp), 0f)) }
        waitForIdle()
    }

    @Test
    fun `removing a document before the focused one keeps the focus where it is`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 1)

        strip.documents = listOf(document(2), document(3))
        waitForIdle()

        assertEquals(StripFocus(2L, 1), strip.state.focused)
        assertTrue(distanceFromCentre(2L, 1) < 1.dp, "document 2's second page is still in the centre")
        assertEquals(emptyList(), strip.focusChanges.toList())
    }

    @Test
    fun `adding a document before the focused one keeps the focus where it is`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 1)

        strip.documents = listOf(document(0)) + three
        waitForIdle()

        assertEquals(StripFocus(2L, 1), strip.state.focused)
        assertTrue(distanceFromCentre(2L, 1) < 1.dp, "document 2's second page is still in the centre")
    }

    @Test
    fun `removing the focused document focuses the next one`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 1)

        strip.documents = listOf(document(1), document(3))
        waitForIdle()

        assertEquals(StripFocus(3L, 0), strip.state.focused)
        assertTrue(isFullyVisible(3L, 0), "document 3's first page is fully visible")
        assertEquals(listOf(StripFocus(3L, 0)), strip.focusChanges.toList())
    }

    @Test
    fun `removing the focused last document focuses the previous one's last page`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 3L, initialPage = 0)

        strip.documents = listOf(document(1), document(2))
        waitForIdle()

        assertEquals(StripFocus(2L, 2), strip.state.focused)
        assertTrue(isFullyVisible(2L, 2), "document 2's last page is fully visible")
    }

    @Test
    fun `a resize between portrait and landscape keeps the focus by key and page`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 1)

        strip.width = 800.dp
        strip.height = 300.dp
        waitForIdle()

        assertEquals(StripFocus(2L, 1), strip.state.focused)
        assertTrue(isFullyVisible(2L, 1), "landscape: document 2's second page is whole")

        strip.width = 300.dp
        strip.height = 500.dp
        waitForIdle()

        assertEquals(StripFocus(2L, 1), strip.state.focused)
        assertTrue(distanceFromCentre(2L, 1) < 1.dp, "portrait: document 2's second page is in place")
        assertEquals(emptyList(), strip.focusChanges.toList())
    }

    @Test
    fun `the strip is one horizontal scroller with a node per page of each open document`() = runComposeUiTest {
        val ten = (0L until 10L).map { document(it, pages = 2) }
        val source = FakeSource { FlatColourDecoder(pageCount = 2) }
        showDocumentStrip(ten, initialKey = 4L, initialPage = 0, source = source)

        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).assertCountEquals(1)
        for (key in 3L..5L) {
            for (page in 0..1) onAllNodesWithContentDescription(describe(key, page)).assertCountEquals(1)
        }
        onAllNodesWithContentDescription(describe(0L, 0)).assertCountEquals(0)
        val range = scroller().fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]
        assertTrue(range.value() > 0f && range.value() < range.maxValue(), "scrolled into the middle")
    }

    @Test
    fun `opening on the last page waits for the document's real page count`() = runComposeUiTest {
        val documents = listOf(document(1, pages = 2), document(2))
        val source = FakeSource { id -> FlatColourDecoder(pageCount = if (id == 1L) 4 else 3) }
        val strip = showDocumentStrip(documents, 1L, initialPage = DocumentStripState.LAST_PAGE, source = source)

        assertEquals(StripFocus(1L, 3), strip.state.focused)
        assertTrue(isFullyVisible(1L, 3), "document 1's fourth and last page is fully visible")
        assertEquals(StripFocus(1L, 3), strip.focusChanges.last())
    }

    private companion object {
        /** Swipes it takes to pan a zoomed Page well past its document's edge. */
        const val PANS = 6

        /** Less than half a wide viewport's 231-dp Page. */
        const val OFF_CENTRE_DP = 90f
    }
}

private fun abs(value: Dp): Dp = if (value < 0.dp) -value else value
