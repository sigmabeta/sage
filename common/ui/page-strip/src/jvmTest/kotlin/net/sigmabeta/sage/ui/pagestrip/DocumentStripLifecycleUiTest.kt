package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.io.Serializable
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** When the document strip opens and closes its documents, and what it never leaks. */
@OptIn(ExperimentalTestApi::class)
class DocumentStripLifecycleUiTest {
    private val three = listOf(document(1), document(2), document(3))

    /**
     * A guard: the strip already closed such a decoder before it checked for cancellation after the
     * open, so this passed before that check too. It keeps the decoder from leaking.
     */
    @Test
    fun `guard - a document that opens after leaving the strip is still closed`() = runComposeUiTest {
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

    @Test
    fun `a document leaving the strip is closed only after its decodes end`() = runComposeUiTest {
        val source = FakeSource().apply { gateDecodes(2L) }
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0, source = source)
        assertTrue(source.decodingNow(2L) > 0, "document 2 is decoding")

        strip.documents = listOf(document(1), document(3))
        waitForIdle()
        assertFalse(2L in source.closed, "not closed mid-decode")

        source.releaseDecodes(2L)
        waitForIdle()
        assertTrue(2L in source.closed)
        assertEquals(emptyList(), source.closedMidDecode)
    }

    @Test
    fun `a document coming back while its last copy is still closing opens again`() = runComposeUiTest {
        val source = FakeSource().apply { gateDecodes(2L) }
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0, source = source)

        strip.documents = listOf(document(1), document(3))
        waitForIdle()
        strip.documents = three
        waitForIdle()
        source.releaseDecodes(2L)
        waitForIdle()

        onAllNodesWithContentDescription(describe(2L, 0)).assertCountEquals(1)
        assertEquals(source.closed.count { it == 2L } + 1, source.opened.count { it == 2L })
        assertTrue(2L in source.openNow)
        assertEquals(emptyList(), source.closedMidDecode)
    }

    @Test
    fun `a page count arriving mid paging drag neither jumps nor misplaces the turn`() = runComposeUiTest {
        val source = FakeSource { id -> FlatColourDecoder(pageCount = if (id == 1L) 5 else 3) }.apply { hold(1L) }
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0, source = source)

        onNodeWithTag(VIEWPORT).performTouchInput {
            down(center)
            moveBy(Offset(px(DRAG_STEP), 0f), delayMillis = DRAG_STEP_MS)
            moveBy(Offset(px(DRAG_STEP), 0f), delayMillis = DRAG_STEP_MS)
        }
        waitForIdle()
        val before = pageBounds(2L, 0).left

        source.release(1L)
        waitForIdle()
        assertTrue(abs((pageBounds(2L, 0).left - before).value) < 1f, "document 2 stayed under the finger")

        onNodeWithTag(VIEWPORT).performTouchInput {
            moveBy(Offset(px(DRAG_STEP), 0f), delayMillis = DRAG_STEP_MS)
            up()
        }
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()
        assertEquals(StripFocus(1L, 4), strip.state.focused)
        assertTrue(isFullyVisible(1L, 4), "document 1's real last page is whole")
    }

    @Test
    fun `a long key and its page survive saving and restoring`() = runComposeUiTest {
        val strip = DocStrip(FakeSource(), three, 300.dp, 500.dp)
        var registry by mutableStateOf(SaveableStateRegistry(null, ::bundleable))
        var present by mutableStateOf(true)
        setTestContent {
            if (present) {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    DocumentStripContent(strip, initialKey = 2L, initialPage = 0)
                }
            }
        }
        waitForIdle()
        press(Key.DirectionRight)
        assertEquals(StripFocus(2L, 1), strip.state.focused)

        // Save, drop the strip and restore it, as a recreated activity would.
        val saved = registry.performSave()
        present = false
        waitForIdle()
        registry = SaveableStateRegistry(saved, ::bundleable)
        present = true
        waitForIdle()

        assertEquals(StripFocus(2L, 1), strip.state.focused)
        assertIs<Long>(strip.state.focused?.key)
        assertTrue(isFullyVisible(2L, 1), "document 2's second page is whole")
    }

    /**
     * Whether [value] could go in an Android Bundle: the strip's own state must be [Serializable];
     * telephoto's is Parcelable there.
     */
    private fun bundleable(value: Any): Boolean =
        value is Serializable || value.javaClass.name.startsWith("me.saket.telephoto.")

    @Test
    fun `leaving the composition closes every document`() = runComposeUiTest {
        val source = FakeSource()
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0, source = source)
        assertEquals(3, source.openNow.size)

        strip.shown = false
        waitForIdle()

        assertEquals(emptyList(), source.openNow)
        assertEquals(source.opened.sorted(), source.closed.sorted())
    }

    @Test
    fun `a list with a repeated key is refused`() = runComposeUiTest {
        val failure = assertFailsWith<IllegalArgumentException> {
            showDocumentStrip(listOf(document(1), document(2), document(1)), initialKey = 1L, initialPage = 0)
        }
        assertTrue("1" in failure.message.orEmpty(), "names the key: ${failure.message}")
    }

    @Test
    fun `the focus moving as documents change is reported after measuring`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 1L, initialPage = 0)

        // The focused document is removed twice: the focus moves on to the next each time.
        strip.documents = listOf(document(2), document(3))
        waitForIdle()
        strip.documents = listOf(document(3))
        waitForIdle()

        assertEquals(StripFocus(3L, 0), strip.state.focused)
        assertEquals(listOf(StripFocus(2L, 0), StripFocus(3L, 0)), strip.focusChanges.toList())
        assertEquals(emptyList(), strip.focusChangesInMeasure)
    }

    /** Document 1 hinted at three Pages and still opening; it has five. */
    private fun longerThanHinted() =
        FakeSource { id -> FlatColourDecoder(pageCount = if (id == 1L) 5 else 3) }.apply { hold(1L) }

    @Test
    fun `a backward turn onto a document still opening lands on its real last page`() = runComposeUiTest {
        val source = longerThanHinted()
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0, source = source)

        press(Key.DirectionLeft)
        assertEquals(StripFocus(1L, 2), strip.state.focused)
        source.release(1L)
        waitForIdle()

        assertEquals(StripFocus(1L, 4), strip.state.focused)
        assertTrue(isFullyVisible(1L, 4), "document 1's real last page is whole")
        assertEquals(listOf(StripFocus(1L, 2), StripFocus(1L, 4)), strip.focusChanges.toList())
    }

    @Test
    fun `a backward drag onto a document still opening lands on its real last page`() = runComposeUiTest {
        val source = longerThanHinted()
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0, source = source)

        drag(startX = -100.dp, endX = 100.dp, durationMillis = SLOW_DRAG_MS)
        assertEquals(StripFocus(1L, 2), strip.state.focused)
        source.release(1L)
        waitForIdle()

        assertEquals(StripFocus(1L, 4), strip.state.focused)
        assertTrue(isFullyVisible(1L, 4), "document 1's real last page is whole")
        assertEquals(listOf(StripFocus(1L, 2), StripFocus(1L, 4)), strip.focusChanges.toList())
    }

    @Test
    fun `removing the last document reports the previous one's real last page`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 3L, initialPage = 0)

        strip.documents = listOf(document(1), document(2))
        waitForIdle()

        assertEquals(StripFocus(2L, 2), strip.state.focused)
        assertEquals(listOf(StripFocus(2L, 2)), strip.focusChanges.toList())
    }

    @Test
    fun `a focus notice still pending as the list empties never reports the last-page request`() =
        runComposeUiTest {
            // Document 2 stays unopened, so the focus falling back onto it keeps the last-Page request.
            val source = FakeSource().apply { hold(2L) }
            val strip = showDocumentStrip(three, initialKey = 3L, initialPage = 0, source = source)

            // Measured without document 3, which moves the focus during measure, and emptied before
            // the notice's effect can run: both in one go on the UI thread.
            val shape = strip.state.shape!!
            runOnUiThread {
                val withoutThree = shape.copy(
                    documents = shape.documents.take(2),
                    keys = shape.keys.take(2),
                    opened = shape.opened.take(2),
                )
                strip.state.onMeasured(withoutThree)
                strip.state.onEmptied(strip.scope)
            }
            strip.documents = emptyList()
            waitForIdle()

            assertTrue(
                strip.focusChanges.none { it.page == DocumentStripState.LAST_PAGE },
                "no raw request reported: ${strip.focusChanges.toList()}",
            )
        }

    @Test
    fun `a document opening with exactly its hinted pages is not reported twice`() = runComposeUiTest {
        val source = FakeSource().apply { hold(2L) }
        val strip = showDocumentStrip(three, initialKey = 3L, initialPage = 0, source = source)

        strip.documents = listOf(document(1), document(2))
        waitForIdle()
        source.release(2L)
        waitForIdle()

        assertEquals(StripFocus(2L, 2), strip.state.focused)
        assertEquals(listOf(StripFocus(2L, 2)), strip.focusChanges.toList())
    }

    @Test
    fun `a document added to a strip emptied while zoomed opens unzoomed`() = runComposeUiTest {
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 1)
        zoomIn(strip, 2f)
        strip.documents = emptyList()
        waitForIdle()

        strip.documents = listOf(document(4))
        waitForIdle()

        assertFalse(strip.state.isZoomed)
        assertEquals(1f, strip.state.drawnScroll!!.first.zoom, 0.01f)
        assertEquals(StripFocus(4L, 0), strip.state.focused)
        assertTrue(isFullyVisible(4L, 0), "document 4's first page is whole, as on first open")
        assertTrue(distanceFromCentre(4L, 0) < 1.dp, "and centred")
    }

    private companion object {
        const val DRAG_STEP_MS = 100L

        /** Three of these make a drag long enough to turn. */
        val DRAG_STEP = 70.dp
    }
}
