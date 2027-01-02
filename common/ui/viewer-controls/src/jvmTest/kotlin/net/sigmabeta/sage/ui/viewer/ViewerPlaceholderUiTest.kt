@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.ui.pagestrip.DecoderState
import net.sigmabeta.sage.ui.pagestrip.StripDocument
import net.sigmabeta.sage.ui.pagestrip.rememberDocumentStripState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A document of four Pages that fails to open, in a strip of several. */
class ViewerPlaceholderUiTest {
    /** Whether the broken document fails to open. A change opens every document again. */
    private var isBroken by mutableStateOf(true)

    /** The Page count the broken document is said to have before it opens. It has [PAGES]. */
    private var hintedPages = PAGES

    /** The layout direction the error was last drawn in. */
    private var errorDirection: LayoutDirection? = null

    /** Shows one [GreyPages] document of a Page either side of the broken one, opened on [page] of [key]. */
    private fun ComposeUiTest.showBroken(
        key: String,
        page: Int,
        size: DpSize,
        retryOnPageTap: Boolean = true,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ): TestViewer = showViewer(size) {
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            BrokenStrip(it, key, page, retryOnPageTap)
        }
    }

    @Composable
    private fun BoxScope.BrokenStrip(viewer: TestViewer, key: String, page: Int, retryOnPageTap: Boolean) {
        val strip = rememberDocumentStripState(key, page, onFocusedChange = { _, now -> viewer.focusedPage = now })
        val documents = remember {
            listOf(BEFORE to 1, BROKEN to hintedPages, AFTER to 1).mapIndexed { id, (key, pages) ->
                StripDocument(key, config(id), pages, GreyPages.ASPECT)
            }
        }
        val fails = isBroken
        val source = remember(fails) {
            DocumentRegionDecoderSource {
                viewer.opens += it.documentId
                if (it.documentId == BROKEN_ID && fails) error("broken")
                GreyPages(if (it.documentId == BROKEN_ID) PAGES else 1)
            }
        }
        ViewerDocumentStrip(
            state = strip,
            documents = documents,
            source = source,
            controls = ViewerControlsState(),
            actionSink = viewer,
            gap = 0.dp,
            placeholder = { broken, state ->
                if (state is DecoderState.Failed) {
                    ViewerPlaceholder(broken, strip, documents) {
                        errorDirection = LocalLayoutDirection.current
                        ViewerError(
                            state,
                            MESSAGE,
                            RETRY,
                            viewer,
                            retryOnPageTap = retryOnPageTap,
                            controlsTakeFocus = false,
                        )
                    }
                }
            },
        )
    }

    private fun ComposeUiTest.turnForward() {
        onNodeWithTag(VIEWPORT).performKeyInput { pressKey(Key.PageDown) }
        mainClock.advanceTimeBy(TURN_MS)
        waitForIdle()
    }

    /** Checks that all of the message and of Retry, each there once, is in the viewport. */
    private fun ComposeUiTest.assertErrorOnScreen(where: String) {
        val viewport = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()
        listOf(MESSAGE, RETRY).forEach { text ->
            val bounds = onNodeWithText(text).getUnclippedBoundsInRoot()
            val isInside = bounds.left >= viewport.left - ROUNDING && bounds.right <= viewport.right + ROUNDING
            assertTrue(isInside, "$where: $text is at $bounds, outside $viewport")
        }
    }

    @Test
    fun `the error is on the Page the reader is on, whichever it is`() = runComposeUiTest {
        val viewer = showBroken(BROKEN, page = 0, size = PORTRAIT)
        repeat(PAGES) { page ->
            assertEquals(page, viewer.focusedPage)
            assertErrorOnScreen("page $page")
            turnForward()
        }
    }

    @Test
    fun `right to left, the error is still on the Page the reader is on`() {
        for (page in 0 until PAGES) {
            runComposeUiTest {
                showBroken(BROKEN, page, PORTRAIT, direction = LayoutDirection.Rtl)
                assertErrorOnScreen("page $page")
                assertEquals(LayoutDirection.Rtl, errorDirection)
            }
        }
    }

    @Test
    fun `a document that opened with more or fewer Pages than hinted and fails to reopen shows the error in place`() {
        for (hint in listOf(1, PAGES + 2)) {
            hintedPages = hint
            isBroken = false
            runComposeUiTest {
                val viewer = showBroken(BROKEN, page = 0, size = PORTRAIT)
                repeat(2) { turnForward() }
                assertEquals(2, viewer.focusedPage)

                runOnIdle { isBroken = true }
                waitForIdle()
                assertEquals(2, viewer.focusedPage)
                assertErrorOnScreen("hinted $hint Pages")
            }
        }
    }

    @Test
    fun `beside the document being read, the error is on the nearest Page`() {
        for (neighbour in listOf(BEFORE, AFTER)) {
            runComposeUiTest {
                showBroken(neighbour, page = 0, size = TWO_PAGES_WIDE)
                assertErrorOnScreen("reading $neighbour")
            }
        }
    }

    @Test
    fun `a tap on the error is one tap on the viewer, and retries once if it may`() {
        for (retryOnPageTap in listOf(true, false)) {
            runComposeUiTest {
                val viewer = showBroken(BROKEN, page = 2, size = PORTRAIT, retryOnPageTap)
                onNodeWithTag(VIEWPORT).performTouchInput { click(Offset(width / 2f, height / 4f)) }
                // Past the double tap's timeout, when the strip would report a tap of its own.
                mainClock.advanceTimeBy(TURN_MS)
                waitForIdle()
                assertEquals(1, viewer.sent<ViewerAction.ScreenTapped>().size, "retryOnPageTap = $retryOnPageTap")
                assertEquals(if (retryOnPageTap) 2 else 1, viewer.opens.count { it == BROKEN_ID })
            }
        }
    }

    @Test
    fun `a swipe that starts on the error moves the strip and is no tap`() = runComposeUiTest {
        val viewer = showBroken(BROKEN, page = 1, size = PORTRAIT)
        onNodeWithTag(VIEWPORT).performTouchInput {
            swipe(center, center - Offset(width * 0.7f, 0f), durationMillis = 300)
        }
        mainClock.advanceTimeBy(TURN_MS)
        waitForIdle()
        assertEquals(2, viewer.focusedPage)
        assertTrue(viewer.sent<ViewerAction.ScreenTapped>().isEmpty())
        assertEquals(1, viewer.opens.count { it == BROKEN_ID })
    }

    private companion object {
        const val BROKEN_ID = 1L
        const val BEFORE = "before"
        const val BROKEN = "broken"
        const val AFTER = "after"
        const val MESSAGE = "Kaputt"
        const val RETRY = "Nochmal"
        const val TURN_MS = 1_500L

        /** Under a pixel on any screen: a place read in dp is not exact. */
        val ROUNDING = 0.1.dp

        /** No wider than an upright phone, which would cut it off. */
        val TWO_PAGES_WIDE = DpSize(360.dp, 240.dp)
    }
}
