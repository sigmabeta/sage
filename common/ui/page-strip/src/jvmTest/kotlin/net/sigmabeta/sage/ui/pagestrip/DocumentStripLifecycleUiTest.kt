package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** When the document strip opens and closes its documents, and what it never leaks. */
@OptIn(ExperimentalTestApi::class)
class DocumentStripLifecycleUiTest {
    private val three = listOf(document(1), document(2), document(3))

    @Test
    fun `a document that opens after leaving the strip is closed`() = runComposeUiTest {
        val source = FakeSource().apply { holdThroughCancellation(3L) }
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0, source = source)

        strip.documents = listOf(document(1), document(2))
        waitForIdle()
        source.release(3L)
        waitForIdle()

        assertEquals(source.opened.count { it == 3L }, source.closed.count { it == 3L })
        assertFalse(3L in source.openNow)
    }

    private val ten = (0L until 10L).map { document(it, pages = 1) }

    private fun onePageSource() = FakeSource { FlatColourDecoder(pageCount = 1) }

    @Test
    fun `scrolling back across the window's edge does not reopen a document`() = runComposeUiTest {
        val source = onePageSource()
        showDocumentStrip(ten, initialKey = 0L, initialPage = 0, source = source)

        repeat(2) { press(Key.DirectionRight) }
        repeat(2) { press(Key.DirectionLeft) }

        assertEquals(1, source.opened.count { it == 0L }, "document 0 was opened once: ${source.opened}")
        assertEquals(1, source.opened.count { it == 3L }, "document 3 was opened once: ${source.opened}")
    }

    @Test
    fun `documents far behind the window are closed`() = runComposeUiTest {
        val source = onePageSource()
        showDocumentStrip(ten, initialKey = 0L, initialPage = 0, source = source)

        repeat(9) { press(Key.DirectionRight) }

        assertTrue(source.closed.containsAll((0L..5L).toList()), "the early documents closed: ${source.closed}")
        assertTrue(source.openNow.size <= 5, "the window and two more: ${source.openNow}")
    }

    @Test
    fun `a failed document is not reopened when it comes back into the window`() = runComposeUiTest {
        val source = onePageSource().apply { failing += 1L }
        val strip = showDocumentStrip(ten, initialKey = 0L, initialPage = 0, source = source)
        assertIs<DecoderState.Failed>(strip.placeholders[1L])

        repeat(6) { press(Key.DirectionRight) }
        repeat(6) { press(Key.DirectionLeft) }

        assertEquals(1, source.attempts.count { it == 1L }, "one attempt: ${source.attempts}")
        val failed = assertIs<DecoderState.Failed>(strip.placeholders[1L])

        source.failing -= 1L
        failed.retry()
        waitForIdle()

        assertEquals(2, source.attempts.count { it == 1L })
        assertTrue(1L in source.openNow)
    }

    @Test
    fun `removing the last document leaves nothing focused and nothing to turn`() = runComposeUiTest {
        val strip = showDocumentStrip(listOf(document(1)), initialKey = 1L, initialPage = 1)

        strip.documents = emptyList()
        waitForIdle()

        assertEquals(null, strip.state.focused)
        assertFalse(strip.state.canTurnForward)
        assertFalse(strip.state.canTurnBackward)
        strip.scope.launch { strip.state.turn(TurnDirection.FORWARD) }
        mainClock.advanceTimeBy(TURN_SETTLE_MS)
        waitForIdle()
        assertEquals(null, strip.state.focused)
        assertEquals(emptyList(), strip.focusChanges.toList())
    }

    @Test
    fun `a document added to an emptied strip is focused`() = runComposeUiTest {
        val strip = showDocumentStrip(listOf(document(1)), initialKey = 1L, initialPage = 0)
        strip.documents = emptyList()
        waitForIdle()

        strip.documents = listOf(document(2))
        waitForIdle()

        assertEquals(StripFocus(2L, 0), strip.state.focused)
        assertTrue(isFullyVisible(2L, 0), "document 2's first page is fully visible")
    }
}
