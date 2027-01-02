package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.PageMargins
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A strip that shows its document without the blank margins. */
@OptIn(ExperimentalTestApi::class)
class StripTrimUiTest {
    private class Trimmed(
        val document: MarginedDecoder,
        trim: MarginTrim,
        width: Dp,
        height: Dp,
    ) {
        lateinit var state: PageStripState
        lateinit var scope: CoroutineScope
        var decoder: DocumentRegionDecoder by mutableStateOf(document)
        var trim by mutableStateOf(trim)
        var width by mutableStateOf(width)
        var height by mutableStateOf(height)
        var shown by mutableStateOf(true)
        var found: PageMargins? = null
    }

    private fun ComposeUiTest.showTrimmed(
        trim: MarginTrim,
        initialPage: Int = 0,
        document: MarginedDecoder = MarginedDecoder(),
        width: Dp = 300.dp,
        height: Dp = 500.dp,
        tilesReady: Boolean = true,
    ): Trimmed {
        if (tilesReady) document.tilesGate.complete(Unit)
        val strip = Trimmed(document, trim, width, height)
        setTestContent {
            strip.state = rememberPageStripState(initialPage, onFocusedPageChange = {})
            strip.scope = rememberCoroutineScope()
            Box(Modifier.viewport(strip.width, strip.height)) {
                if (strip.shown) {
                    PageStrip(
                        state = strip.state,
                        decoder = strip.decoder,
                        onTap = {},
                        modifier = Modifier.fillMaxSize(),
                        trim = strip.trim,
                        onMarginsFound = { strip.found = it },
                    )
                }
            }
        }
        waitForIdle()
        return strip
    }

    private fun ComposeUiTest.page(page: Int): DpRect =
        onNodeWithContentDescription("page ${page + 1}").getUnclippedBoundsInRoot()

    /** The Page's shape, and so whether it is trimmed. */
    private fun ComposeUiTest.aspectOf(page: Int): Float = page(page).let { it.width / it.height }

    private fun ComposeUiTest.assertTrimmed(page: Int = 0) =
        assertEquals(TRIMMED_ASPECT, aspectOf(page), ASPECT_TOLERANCE, "not trimmed")

    private fun ComposeUiTest.assertWhole(page: Int = 0) =
        assertEquals(WHOLE_ASPECT, aspectOf(page), ASPECT_TOLERANCE, "not whole")

    /** Lets the looks go on, and waits until their result could be shown. */
    private fun ComposeUiTest.letFind(strip: Trimmed) {
        strip.document.looksGate.complete(Unit)
        waitUntil(timeoutMillis = FIND_MS) { strip.found != null }
        waitForIdle()
    }

    private fun ComposeUiTest.zoomIn(strip: Trimmed, factor: Float) {
        strip.scope.launch {
            strip.state.zoomableState.zoomTo(factor, animationSpec = SnapSpec())
        }
        waitForIdle()
    }

    @Test
    fun `nothing is looked for or trimmed unless asked`() = runComposeUiTest {
        val strip = showTrimmed(MarginTrim.Off)
        assertWhole()
        assertEquals(emptyList(), strip.document.looks)
        assertNull(strip.found)
    }

    @Test
    fun `known margins trim from the first frame and nothing is looked for`() = runComposeUiTest {
        mainClock.autoAdvance = false
        val strip = showTrimmed(MarginTrim.Known(MarginedDecoder.EXACT), initialPage = 2)
        assertTrimmed(page = 2)
        assertTrue(isFullyVisible(2))
        mainClock.autoAdvance = true
        waitForIdle()
        assertTrimmed(page = 2)
        assertEquals(emptyList(), strip.document.looks)
    }

    @Test
    fun `exactly what is left of each Page is drawn, with no seam`() = runComposeUiTest {
        // Two Pages and two halves: two seams between Pages, and sharp tiles.
        val exact = MarginedDecoder.EXACT
        // Cuts a little into the ink on every side: a tile's pixels are within half a pixel of their exact place.
        val inside = PageMargins(exact.left + 0.01f, exact.top + 0.01f, exact.right + 0.01f, exact.bottom + 0.01f)
        val strip = showTrimmed(MarginTrim.Known(inside), initialPage = 2, width = 900.dp, height = 403.dp)
        for (zoom in listOf(1f, 1.37f, 2.6f)) {
            zoomIn(strip, zoom)
            val pixels = onNodeWithTag(VIEWPORT).captureToImage().toPixelMap()
            for (row in listOf(1, pixels.height / 2, pixels.height - 2)) {
                val odd = (0 until pixels.width).filter { pixels[it, row] != Color.Black }
                assertEquals(emptyList(), odd, "columns of row $row that aren't ink at zoom $zoom")
            }
        }
    }

    @Test
    fun `the paper that is left is where the margins say`() = runComposeUiTest {
        val exact = MarginedDecoder.EXACT
        // 144 virtual pixels of paper are left on either side of the ink, which is 400 dp high and so 4.4 to a dp.
        val space = PageMargins(exact.left - 0.072f, exact.top, exact.right - 0.072f, exact.bottom)
        showTrimmed(MarginTrim.Known(space), width = 400.dp, height = 400.dp)
        val pixels = onNodeWithTag(VIEWPORT).captureToImage().toPixelMap()
        val ink = (0 until pixels.width).filter { pixels[it, pixels.height / 2] == Color.Black }
        assertEquals(px(32.7.dp), ink.first().toFloat(), 2f)
        assertEquals(px(360.dp), ink.last() + 1f, 2f)
    }

    @Test
    fun `the margins are looked for after the tiles and the whole Pages are shown meanwhile`() = runComposeUiTest {
        val strip = showTrimmed(MarginTrim.Find, tilesReady = false)
        assertWhole()
        assertTrue(strip.document.tiles.isNotEmpty())
        assertEquals(emptyList(), strip.document.looks, "looked while tiles were waited for")

        strip.document.tilesGate.complete(Unit)
        waitUntil { strip.document.looks.isNotEmpty() }
        waitForIdle()
        assertEquals(listOf(0), strip.document.looks, "more than one Page is looked at at once")
        assertWhole()
        letFind(strip)
        assertEquals((0 until 5).toList(), strip.document.looks)
        assertTrimmed()
        val found = checkNotNull(strip.found)
        assertTrue(found.left in 0.1f..MarginedDecoder.EXACT.left && found.top in 0.2f..MarginedDecoder.EXACT.top)
    }

    @Test
    fun `a later Page stays when the trim arrives and is drawn in every frame`() = runComposeUiTest {
        val strip = showTrimmed(MarginTrim.Find, initialPage = 3)
        mainClock.autoAdvance = false
        strip.document.looksGate.complete(Unit)
        var frames = 0
        while (abs(aspectOf(3) - TRIMMED_ASPECT) > ASPECT_TOLERANCE) {
            check(frames++ < MANY_FRAMES) { "the trim never arrived" }
            Thread.sleep(2)
            mainClock.advanceTimeByFrame()
            assertEquals(Color.Black, colourAtCentre())
        }
        repeat(SETTLE_FRAMES) {
            assertTrue(distanceFromCentre(3) < 1.dp, "the Page moved")
            assertTrue(isFullyVisible(3))
            assertEquals(Color.Black, colourAtCentre())
            mainClock.advanceTimeByFrame()
        }
        assertEquals(3, strip.state.focusedPage)
        // The next Page is a Turn away as before.
        mainClock.autoAdvance = true
        press(Key.DirectionRight)
        assertTrue(distanceFromCentre(4) < 1.dp)
    }

    @Test
    fun `in a wide viewport the focused Page stays where it is`() = runComposeUiTest {
        val strip = showTrimmed(MarginTrim.Find, initialPage = 2, width = 900.dp, height = 400.dp)
        val before = page(2).let { (it.left + it.right) / 2 }
        letFind(strip)
        assertTrimmed(page = 2)
        val after = page(2).let { (it.left + it.right) / 2 }
        assertTrue(abs((after - before).value) < 1f, "from $before to $after")
        assertEquals(2, strip.state.focusedPage)
    }

    @Test
    fun `a zoomed strip is trimmed once it is back at its fitted size`() = runComposeUiTest {
        val strip = showTrimmed(MarginTrim.Find, initialPage = 1)
        zoomIn(strip, 2f)
        val before = page(1)
        letFind(strip)
        assertEquals(before, page(1), "the zoomed Page moved")

        press(Key.DirectionRight)
        waitForIdle()
        assertTrimmed(page = 1)
        assertEquals(1, strip.state.focusedPage)
        assertTrue(isFullyVisible(1))
    }

    /**
     * A strip whose last look is under way and only waits for its gate. Each look waits for the strip to be at rest
     * before it starts, so only then can a trim be found while something moves.
     */
    private fun ComposeUiTest.showInLastLook(initialPage: Int, width: Dp = 300.dp, height: Dp = 500.dp): Trimmed {
        val document = MarginedDecoder(firstGatedLook = LAST_PAGE)
        val strip = showTrimmed(MarginTrim.Find, initialPage, document, width, height)
        waitUntil(timeoutMillis = FIND_MS) { LAST_PAGE in document.looks }
        waitForIdle()
        assertNull(strip.found)
        return strip
    }

    /** Opens the gate and waits until the margins are found, without moving the clock on. */
    private fun ComposeUiTest.findNow(strip: Trimmed) = findNow(strip.document) { strip.found != null }

    private fun ComposeUiTest.findNow(document: MarginedDecoder, isFound: () -> Boolean) {
        document.looksGate.complete(Unit)
        val end = System.nanoTime() + FIND_MS * 1_000_000
        while (!isFound()) {
            check(System.nanoTime() < end) { "nothing was found" }
            Thread.sleep(2)
            mainClock.advanceTimeBy(0)
            runOnUiThread { }
        }
    }

    @Test
    fun `a Turn lands before the trim arrives`() = runComposeUiTest {
        val strip = showInLastLook(initialPage = 1)
        mainClock.autoAdvance = false
        onNodeWithTag(VIEWPORT).performKeyInput { pressKey(Key.DirectionRight) }
        mainClock.advanceTimeBy(HALF_TURN_MS)
        findNow(strip)
        val apart = mutableListOf(distanceFromCentre(2).value)
        assertTrue(apart.first() > 1f, "the Turn had landed already")
        while (apart.last() > 1f) {
            assertWhole(page = 2)
            mainClock.advanceTimeByFrame()
            apart += distanceFromCentre(2).value
            check(apart.size < MANY_FRAMES) { "the Turn never landed" }
        }
        assertTrue(apart.size > 3, "the Turn jumped to its end: $apart")
        assertTrue(apart.zipWithNext().all { (a, b) -> b <= a + 1f }, "the Turn went back: $apart")
        mainClock.autoAdvance = true
        waitForIdle()
        assertTrimmed(page = 2)
        assertEquals(2, strip.state.focusedPage)
        assertTrue(distanceFromCentre(2) < 1.dp)
    }

    @Test
    fun `a Page under a finger is not trimmed until it is let go`() = listOf(300.dp, 900.dp).forEach { width ->
        runComposeUiTest {
            val strip = showInLastLook(initialPage = 1, width = width, height = 420.dp)
            onNodeWithTag(VIEWPORT).performTouchInput {
                down(center)
                repeat(4) { moveBy(Offset(-px(20.dp), 0f), delayMillis = SLOW_MOVE_MS) }
            }
            val dragged = page(1)
            findNow(strip)
            repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
            waitForIdle()
            assertWhole(page = 1)
            assertEquals(dragged, page(1), "the Page moved under the finger")
            onNodeWithTag(VIEWPORT).performTouchInput { up() }
            mainClock.advanceTimeBy(TAP_SETTLE_MS)
            waitForIdle()
            assertTrimmed(page = 1)
            assertTrue(isFullyVisible(strip.state.focusedPage))
        }
    }

    @Test
    fun `a strip beside bars that slide in is trimmed once they are in`() = runComposeUiTest {
        val strip = showInLastLook(initialPage = 2, width = 700.dp)
        mainClock.autoAdvance = false
        repeat(RESIZE_FRAMES) { frame ->
            strip.height = 500.dp - 80.dp * ((frame + 1) / RESIZE_FRAMES.toFloat())
            mainClock.advanceTimeByFrame()
            if (frame == RESIZE_FRAMES / 2) findNow(strip)
            assertWhole(page = 2)
            assertTrue(isFullyVisible(2))
            assertTrue(distanceFromCentre(2) < 2.dp)
        }
        mainClock.autoAdvance = true
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()
        assertTrimmed(page = 2)
        assertTrue(isFullyVisible(2))
        assertEquals(2, strip.state.focusedPage)
    }

    @Test
    fun `whole Pages come back at once when it is turned off, and the trim when it is turned on`() =
        runComposeUiTest {
            val strip = showTrimmed(MarginTrim.Find, initialPage = 3)
            letFind(strip)
            val trimmed = page(3)
            val looks = strip.document.looks.size
            strip.trim = MarginTrim.Off
            waitForIdle()
            assertWhole(page = 3)
            assertTrue(distanceFromCentre(3) < 1.dp)
            strip.trim = MarginTrim.Find
            waitForIdle()
            assertEquals(trimmed, page(3))
            assertEquals(looks, strip.document.looks.size, "looked for again")
        }

    @Test
    fun `turned off while zoomed the spot in the middle stays`() = runComposeUiTest {
        val strip = showTrimmed(MarginTrim.Known(MarginedDecoder.EXACT), initialPage = 2)
        zoomIn(strip, 2f)
        onNodeWithTag(VIEWPORT).performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(-px(15.dp), -px(20.dp)), delayMillis = SLOW_MOVE_MS) }
            up()
        }
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()
        val before = spotInMiddle(strip, MarginedDecoder.EXACT)
        strip.trim = MarginTrim.Off
        waitForIdle()
        val after = spotInMiddle(strip, PageMargins.None)
        assertEquals(before.x, after.x, 0.003f)
        assertEquals(before.y, after.y, 0.003f)
        assertTrue(strip.state.isZoomed)
        assertEquals(2, strip.state.focusedPage)
    }

    /** What is in the middle of the viewport, as a part of the whole focused Page. */
    private fun ComposeUiTest.spotInMiddle(strip: Trimmed, margins: PageMargins): Offset {
        val zoom = strip.state.zoomableState.contentTransformation.scale.scaleX
        val page = page(strip.state.focusedPage)
        val viewport = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()
        val fitted = onNodeWithContentDescription("page ${strip.state.focusedPage + 1}").fetchSemanticsNode().size
        val across = ((viewport.left + viewport.right) / 2 - page.left) / ((fitted.width / stripDensity).dp * zoom)
        val down = ((viewport.top + viewport.bottom) / 2 - page.top) / ((fitted.height / stripDensity).dp * zoom)
        return Offset(margins.left + across * margins.keptWidth, margins.top + down * margins.keptHeight)
    }

    @Test
    fun `other paper under the same document keeps the trim`() = runComposeUiTest {
        val strip = showTrimmed(MarginTrim.Find)
        letFind(strip)
        val looks = strip.document.looks.size
        mainClock.autoAdvance = false
        strip.decoder = object : DocumentRegionDecoder by strip.document {}
        repeat(SETTLE_FRAMES) {
            mainClock.advanceTimeByFrame()
            assertTrimmed()
        }
        assertEquals(looks, strip.document.looks.size, "looked for again")
    }

    @Test
    fun `the search ends with the document`() = runComposeUiTest {
        val strip = showTrimmed(MarginTrim.Find)
        waitUntil { strip.document.looks.size == 1 }
        strip.shown = false
        waitForIdle()
        strip.document.looksGate.complete(Unit)
        Thread.sleep(50)
        waitForIdle()
        assertEquals(1, strip.document.looks.size)
        assertNull(strip.found)
    }

    @Test
    fun `a trimmed strip that is resized and back is where it was`() = runComposeUiTest {
        val strip = showTrimmed(MarginTrim.Known(MarginedDecoder.EXACT), initialPage = 2, width = 700.dp)
        val before = page(2)
        mainClock.autoAdvance = false
        listOf(420.dp, 500.dp).forEach { height ->
            val from = strip.height
            repeat(RESIZE_FRAMES) { frame ->
                strip.height = from + (height - from) * ((frame + 1) / RESIZE_FRAMES.toFloat())
                mainClock.advanceTimeByFrame()
                assertTrue(isFullyVisible(2))
                assertEquals(Color.Black, colourAtCentre())
            }
            mainClock.advanceTimeBy(TAP_SETTLE_MS)
        }
        assertEquals(before, page(2))
    }

    @Test
    fun `documents of one strip are trimmed each on its own and the focused Page stays`() = runComposeUiTest {
        val decoders = (1L..3L).associateWith { MarginedDecoder(pageCount = 2) }
        decoders.values.forEach { it.tilesGate.complete(Unit) }
        val whole = decoders.keys.map { document(it, pages = 2, aspect = WHOLE_ASPECT).copy(trim = MarginTrim.Find) }
        val strip = showDocumentStrip(whole, 2L, 0, FakeSource { decoders.getValue(it) }, width = 900.dp)
        val before = centreOnScreen(2L, 0)
        fun aspect(key: Long) = pageBounds(key, 0).let { it.width / it.height }

        // Looks take their turns, so each is let go before the next can start.
        for (key in listOf(1L, 2L, 3L)) {
            decoders.getValue(key).looksGate.complete(Unit)
            repeat(SETTLE_FRAMES) {
                Thread.sleep(2)
                mainClock.advanceTimeByFrame()
            }
            assertTrue(abs((centreOnScreen(2L, 0) - before).value) < 1f, "the focused Page moved at document $key")
        }
        waitUntil(timeoutMillis = FIND_MS) { strip.marginsFound.size == 3 }
        waitForIdle()
        decoders.keys.forEach { assertEquals(TRIMMED_ASPECT, aspect(it), ASPECT_TOLERANCE, "document $it") }
        assertTrue(abs((centreOnScreen(2L, 0) - before).value) < 1f, "the focused Page moved")
        assertEquals(StripFocus(2L, 0), strip.state.focused)
        assertEquals(0, strip.moves)
    }

    @Test
    fun `documents are not trimmed during a Turn or under a finger`() = listOf(true, false).forEach { isTurn ->
        runComposeUiTest {
            val decoder = MarginedDecoder(firstGatedLook = LAST_PAGE).apply { tilesGate.complete(Unit) }
            val whole = document(1L, pages = 5, aspect = WHOLE_ASPECT).copy(trim = MarginTrim.Find)
            val strip = showDocumentStrip(listOf(whole), 1L, 1, FakeSource { decoder })
            waitUntil(timeoutMillis = FIND_MS) { LAST_PAGE in decoder.looks }
            waitForIdle()
            fun aspect() = pageBounds(1L, 1).let { it.width / it.height }

            mainClock.autoAdvance = false
            if (isTurn) {
                onNodeWithTag(VIEWPORT).performKeyInput { pressKey(Key.DirectionRight) }
            } else {
                onNodeWithTag(VIEWPORT).performTouchInput {
                    down(center)
                    moveBy(Offset(-px(60.dp), 0f), delayMillis = SLOW_MOVE_MS)
                }
            }
            mainClock.advanceTimeBy(HALF_TURN_MS / 2)
            findNow(decoder) { 1L in strip.marginsFound }
            repeat(4) {
                mainClock.advanceTimeByFrame()
                assertEquals(WHOLE_ASPECT, aspect(), ASPECT_TOLERANCE, "trimmed too soon, a Turn: $isTurn")
            }
            if (!isTurn) onNodeWithTag(VIEWPORT).performTouchInput { up() }
            mainClock.autoAdvance = true
            mainClock.advanceTimeBy(TAP_SETTLE_MS)
            waitForIdle()
            assertEquals(TRIMMED_ASPECT, aspect(), ASPECT_TOLERANCE)
            assertEquals(StripFocus(1L, if (isTurn) 2 else 1), strip.state.focused)
        }
    }

    @Test
    fun `a zoomed trimmed Page is sharpened where it is shown`() = runComposeUiTest {
        val strip = showTrimmed(MarginTrim.Known(MarginedDecoder.EXACT), initialPage = 3)
        val before = strip.document.tiles.size
        zoomIn(strip, 3f)
        val sharp = strip.document.tiles.drop(before)
        // The middle of the ink of Page 4 is in the middle of the viewport.
        val middle = MarginedDecoder.INK.translate(3 * MarginedDecoder.WIDTH, 0).center
        assertTrue(sharp.any { (region, _) -> region.contains(middle) }, "$middle is in none of $sharp")
    }

    @Test
    fun `a document before the focused one is trimmed without moving it`() = runComposeUiTest {
        val decoders = (1L..2L).associateWith { MarginedDecoder(pageCount = 2) }
        decoders.values.forEach { it.tilesGate.complete(Unit) }
        decoders.getValue(1L).looksGate.complete(Unit)
        val documents = listOf(
            document(1L, pages = 2, aspect = WHOLE_ASPECT).copy(trim = MarginTrim.Find),
            document(2L, pages = 2, aspect = WHOLE_ASPECT),
        )
        val strip = showDocumentStrip(documents, 2L, 0, FakeSource { decoders.getValue(it) })
        waitUntil(timeoutMillis = FIND_MS) { 1L in strip.marginsFound }
        waitForIdle()
        assertTrue(distanceFromCentre(2L, 0) < 1.dp)
        assertEquals(WHOLE_ASPECT, pageBounds(2L, 0).let { it.width / it.height }, ASPECT_TOLERANCE)
        assertEquals(TRIMMED_ASPECT, pageBounds(1L, 0).let { it.width / it.height }, ASPECT_TOLERANCE)
        assertEquals(emptyList(), decoders.getValue(2L).looks)
        press(Key.DirectionLeft)
        assertTrue(distanceFromCentre(1L, 1) < 1.dp)
    }

    @Test
    fun `an open document is trimmed once asked and stays put when the app hands back what was found`() =
        runComposeUiTest {
            val decoder = MarginedDecoder(pageCount = 2).apply {
                tilesGate.complete(Unit)
                looksGate.complete(Unit)
            }
            val whole = document(1L, pages = 2, aspect = WHOLE_ASPECT)
            val strip = showDocumentStrip(listOf(whole), 1L, 1, FakeSource { decoder })
            assertEquals(emptyList(), decoder.looks)

            strip.documents = listOf(whole.copy(trim = MarginTrim.Find))
            waitUntil(timeoutMillis = FIND_MS) { 1L in strip.marginsFound }
            waitForIdle()
            val trimmed = pageBounds(1L, 1)
            assertEquals(TRIMMED_ASPECT, trimmed.width / trimmed.height, ASPECT_TOLERANCE)

            strip.documents = listOf(whole.copy(trim = MarginTrim.Known(strip.marginsFound.getValue(1L))))
            waitForIdle()
            assertEquals(trimmed, pageBounds(1L, 1))
            assertEquals(listOf(0, 1), decoder.looks)
            assertEquals(listOf(1L), strip.source.opened)

            strip.documents = listOf(whole)
            waitForIdle()
            assertEquals(WHOLE_ASPECT, pageBounds(1L, 1).let { it.width / it.height }, ASPECT_TOLERANCE)
            assertTrue(distanceFromCentre(1L, 1) < 1.dp)
        }

    @Test
    fun `a placeholder has the size of the trimmed Page from the first frame`() = runComposeUiTest {
        val decoder = MarginedDecoder(pageCount = 1).apply { tilesGate.complete(Unit) }
        val source = FakeSource { decoder }.apply { hold(1L) }
        val known = document(1L, pages = 1, aspect = WHOLE_ASPECT)
            .copy(trim = MarginTrim.Known(MarginedDecoder.EXACT))
        showDocumentStrip(listOf(known), 1L, 0, source)
        val waiting = onNodeWithTag(placeholderTag(1L)).getUnclippedBoundsInRoot()
        source.release(1L)
        waitForIdle()
        assertEquals(waiting, pageBounds(1L, 0))
    }

    private companion object {
        const val WHOLE_ASPECT = MarginedDecoder.WIDTH / MarginedDecoder.HEIGHT.toFloat()

        /** Of [MarginedDecoder.EXACT]. What is found leaves a little more, about in proportion. */
        val TRIMMED_ASPECT = MarginedDecoder.INK.width / MarginedDecoder.INK.height.toFloat()
        const val ASPECT_TOLERANCE = 0.015f

        const val FIND_MS = 20_000L
        const val MANY_FRAMES = 2_000

        /** Of a [MarginedDecoder]'s five. */
        const val LAST_PAGE = 4
    }
}
