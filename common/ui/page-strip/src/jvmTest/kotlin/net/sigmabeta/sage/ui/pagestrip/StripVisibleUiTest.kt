@file:OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import me.saket.telephoto.zoomable.ZoomableState
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * That a strip's Page is drawn as the strip appears, opened for the first time or restored from saved state (as
 * after Back from a screen that covered it).
 *
 * Over each strip are captions that turn transparent once the strip can Turn, as a viewer's controls do. Their
 * layers change in the very pass that lays the strip out, which once made the strip's own layer transparent. It
 * stayed so unless something changed that layer again. Every case here failed then; ways of appearing that always
 * recovered, such as a [DocumentStrip] at its first Page, have none.
 *
 * Coroutines run as soon as they are resumed here, as in the UI-test harness that apps use. Queued, they changed
 * the strip's layer once more a frame later, which hid the fault. They run on whichever thread resumes them, so
 * the test resumes them on the UI thread only.
 */
class StripVisibleUiTest {
    private val source = FakeSource { FlatColourDecoder(pageCount = 3, pageColour = { COLOURS[it] }) }

    /** The Page the strip opens on. */
    private var initialPage = 0

    private lateinit var scope: CoroutineScope
    private lateinit var zoomableState: ZoomableState

    @Composable
    private fun OnePageStrip() {
        val state = rememberPageStripState(initialPage, onFocusedPageChange = {})
        zoomableState = state.zoomableState
        val decoder = rememberDocumentRegionDecoder(source, document(ID).config)
        PageStrip(state, decoder.decoderOrNull, onTap = {}, modifier = Modifier.fillMaxSize())
        Captions { state.canTurnForward || state.canTurnBackward }
    }

    @Composable
    private fun OneDocumentStrip() {
        val state = rememberDocumentStripState(ID, initialPage, onFocusedChange = { _, _ -> })
        zoomableState = state.zoomableState
        // One Page until the document opens, so that its real shape arrives with it.
        DocumentStrip(state, listOf(document(ID, pages = 1)), source, onTap = {}, modifier = Modifier.fillMaxSize())
        Captions { state.canTurnForward || state.canTurnBackward }
    }

    @Composable
    private fun Captions(isHidden: () -> Boolean) = repeat(CAPTIONS) {
        Box(Modifier.size(20.dp).graphicsLayer { alpha = if (isHidden()) 0f else 1f })
    }

    private val pageStrip: @Composable () -> Unit = { OnePageStrip() }
    private val documentStrip: @Composable () -> Unit = { OneDocumentStrip() }

    @Test
    fun `PageStrip - a later page is drawn on opening when its document opens late`() =
        checkOpened(pageStrip, page = 1, late = Late.OPEN)

    @Test
    fun `DocumentStrip - a later page is drawn on opening`() = checkOpened(documentStrip, page = 1)

    @Test
    fun `DocumentStrip - a later page is drawn on opening when its document opens late`() =
        checkOpened(documentStrip, page = 1, late = Late.OPEN)

    @Test
    fun `DocumentStrip - a later page is drawn on opening when its tiles decode late`() =
        checkOpened(documentStrip, page = 1, late = Late.DECODE)

    @Test
    fun `PageStrip - the first page is drawn on restoring`() = checkRestored(pageStrip)

    @Test
    fun `PageStrip - a later page is drawn on restoring`() = checkRestored(pageStrip, turns = 1)

    @Test
    fun `PageStrip - a zoomed page is drawn on restoring`() = checkRestored(pageStrip, turns = 1, zoom = 2f)

    @Test
    fun `PageStrip - the first page is drawn on restoring when its document opens late`() =
        checkRestored(pageStrip, late = Late.OPEN)

    @Test
    fun `PageStrip - a later page is drawn on restoring when its document opens late`() =
        checkRestored(pageStrip, turns = 1, late = Late.OPEN)

    @Test
    fun `PageStrip - a zoomed page is drawn on restoring when its document opens late`() =
        checkRestored(pageStrip, turns = 1, zoom = 2f, late = Late.OPEN)

    @Test
    fun `PageStrip - the first page is drawn on restoring when its tiles decode late`() =
        checkRestored(pageStrip, late = Late.DECODE)

    @Test
    fun `PageStrip - a later page is drawn on restoring when its tiles decode late`() =
        checkRestored(pageStrip, turns = 1, late = Late.DECODE)

    @Test
    fun `PageStrip - a zoomed page is drawn on restoring when its tiles decode late`() =
        checkRestored(pageStrip, turns = 1, zoom = 2f, late = Late.DECODE)

    @Test
    fun `DocumentStrip - a later page is drawn on restoring`() = checkRestored(documentStrip, turns = 1)

    @Test
    fun `DocumentStrip - a zoomed page is drawn on restoring`() = checkRestored(documentStrip, turns = 1, zoom = 2f)

    @Test
    fun `DocumentStrip - a later page is drawn on restoring when its document opens late`() =
        checkRestored(documentStrip, turns = 1, late = Late.OPEN)

    @Test
    fun `DocumentStrip - a zoomed page is drawn on restoring when its document opens late`() =
        checkRestored(documentStrip, turns = 1, zoom = 2f, late = Late.OPEN)

    @Test
    fun `DocumentStrip - a later page is drawn on restoring when its tiles decode late`() =
        checkRestored(documentStrip, turns = 1, late = Late.DECODE)

    @Test
    fun `DocumentStrip - a zoomed page is drawn on restoring when its tiles decode late`() =
        checkRestored(documentStrip, turns = 1, zoom = 2f, late = Late.DECODE)

    /** What the strip waits for, after it is first shown. */
    private enum class Late { NOTHING, OPEN, DECODE }

    /**
     * Shows [strip], Turns it [turns] times and zooms it to [zoom], then saves it, drops it and
     * restores it, and checks that the same Page is drawn at the viewport's centre and at the same zoom.
     */
    private fun checkRestored(
        strip: @Composable () -> Unit,
        turns: Int = 0,
        zoom: Float = 1f,
        late: Late = Late.NOTHING,
    ) = runComposeUiTest(ComposeUiTestConfig(effectContext = UnconfinedTestDispatcher())) {
        var registry by mutableStateOf(SaveableStateRegistry(null) { true })
        var present by mutableStateOf(true)
        setTestContent {
            scope = rememberCoroutineScope()
            Box(Modifier.viewport(300.dp, 500.dp)) {
                if (present) CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content = strip)
            }
        }
        waitForIdle()
        repeat(turns) { press(Key.DirectionRight) }
        if (zoom != 1f) runOnUiThread { scope.launch { zoomableState.zoomTo(zoom) } }
        waitForIdle()
        assertEquals(COLOURS[turns], colourAtCentre(), "before saving")

        val saved = runOnUiThread { registry.performSave().also { present = false } }
        waitForIdle()
        runOnUiThread {
            if (late == Late.OPEN) source.hold(ID)
            if (late == Late.DECODE) source.gateDecodes(ID)
            registry = SaveableStateRegistry(saved) { true }
            present = true
        }
        waitForIdle()
        // Drawn once with nothing to show, as a viewer is while its document opens.
        if (late != Late.NOTHING) colourAtCentre()
        runOnUiThread {
            source.release(ID)
            source.releaseDecodes(ID)
        }
        waitForIdle()

        assertEquals(COLOURS[turns], colourAtCentre(), "after restoring")
        assertEquals(zoom, zoomableState.contentTransformation.scale.scaleX, ZOOM_TOLERANCE)
    }

    /** Opens [strip] for the first time, on [page], and checks that the Page is drawn. */
    private fun checkOpened(strip: @Composable () -> Unit, page: Int, late: Late = Late.NOTHING) =
        runComposeUiTest(ComposeUiTestConfig(effectContext = UnconfinedTestDispatcher())) {
            initialPage = page
            if (late == Late.OPEN) source.hold(ID)
            if (late == Late.DECODE) source.gateDecodes(ID)
            setTestContent { Box(Modifier.viewport(300.dp, 500.dp)) { strip() } }
            waitForIdle()
            if (late != Late.NOTHING) colourAtCentre()
            runOnUiThread {
                source.release(ID)
                source.releaseDecodes(ID)
            }
            waitForIdle()

            assertEquals(COLOURS[page], colourAtCentre(), "after opening")
        }

    private companion object {
        const val ID = 1L

        /**
         * Compose runs the layers changed by one pass in no fixed order, and only those run while the strip's own
         * is filled in could spoil it. With this many, one nearly always does.
         */
        const val CAPTIONS = 99

        val COLOURS = listOf(Color.Red, Color.Green, Color.Blue)
    }
}
