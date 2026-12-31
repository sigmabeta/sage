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
 * What a strip draws once it is restored from saved state, as after Back from a screen that covered it.
 *
 * Over each strip is a caption that turns transparent once the strip can Turn, as a viewer's controls do. Its
 * layer changes in the very pass that lays the strip out, which once made the strip's own layer transparent. A
 * strip opened for the first time then pans to its Page, which hid that; a restored one is already there.
 *
 * Coroutines run as soon as they are resumed here, as in the UI-test harness that apps use. Queued, they changed
 * the strip's layer once more a frame later, which hid it too.
 */
class RestoredStripUiTest {
    private val source = FakeSource { FlatColourDecoder(pageCount = 3, pageColour = { COLOURS[it] }) }

    private lateinit var scope: CoroutineScope
    private lateinit var zoomableState: ZoomableState

    @Composable
    private fun OnePageStrip() {
        val state = rememberPageStripState(initialPage = 0, onFocusedPageChange = {})
        zoomableState = state.zoomableState
        val decoder = rememberDocumentRegionDecoder(source, document(ID).config)
        PageStrip(state, decoder.decoderOrNull, onTap = {}, modifier = Modifier.fillMaxSize())
        Caption { state.canTurnForward }
    }

    @Composable
    private fun OneDocumentStrip() {
        val state = rememberDocumentStripState(initialKey = ID, initialPage = 0, onFocusedChange = { _, _ -> })
        zoomableState = state.zoomableState
        DocumentStrip(state, listOf(document(ID)), source, onTap = {}, modifier = Modifier.fillMaxSize())
        Caption { state.canTurnForward }
    }

    @Composable
    private fun Caption(isHidden: () -> Boolean) =
        Box(Modifier.size(20.dp).graphicsLayer { alpha = if (isHidden()) 0f else 1f })

    private val pageStrip: @Composable () -> Unit = { OnePageStrip() }
    private val documentStrip: @Composable () -> Unit = { OneDocumentStrip() }

    @Test
    fun `PageStrip - the first page is drawn`() = check(pageStrip)

    @Test
    fun `PageStrip - a later page is drawn`() = check(pageStrip, turns = 1)

    @Test
    fun `PageStrip - a zoomed page is drawn`() = check(pageStrip, turns = 1, zoom = 2f)

    @Test
    fun `PageStrip - the first page is drawn when its document opens late`() = check(pageStrip, late = Late.OPEN)

    @Test
    fun `PageStrip - a later page is drawn when its document opens late`() =
        check(pageStrip, turns = 1, late = Late.OPEN)

    @Test
    fun `PageStrip - a zoomed page is drawn when its document opens late`() =
        check(pageStrip, turns = 1, zoom = 2f, late = Late.OPEN)

    @Test
    fun `PageStrip - the first page is drawn when its tiles decode late`() = check(pageStrip, late = Late.DECODE)

    @Test
    fun `PageStrip - a later page is drawn when its tiles decode late`() =
        check(pageStrip, turns = 1, late = Late.DECODE)

    @Test
    fun `DocumentStrip - the first page is drawn`() = check(documentStrip)

    @Test
    fun `DocumentStrip - a later page is drawn`() = check(documentStrip, turns = 1)

    @Test
    fun `DocumentStrip - a zoomed page is drawn`() = check(documentStrip, turns = 1, zoom = 2f)

    @Test
    fun `DocumentStrip - the first page is drawn when its document opens late`() =
        check(documentStrip, late = Late.OPEN)

    @Test
    fun `DocumentStrip - a later page is drawn when its document opens late`() =
        check(documentStrip, turns = 1, late = Late.OPEN)

    @Test
    fun `DocumentStrip - a zoomed page is drawn when its document opens late`() =
        check(documentStrip, turns = 1, zoom = 2f, late = Late.OPEN)

    @Test
    fun `DocumentStrip - the first page is drawn when its tiles decode late`() =
        check(documentStrip, late = Late.DECODE)

    @Test
    fun `DocumentStrip - a later page is drawn when its tiles decode late`() =
        check(documentStrip, turns = 1, late = Late.DECODE)

    /** What the restored strip waits for, after it is first shown again. */
    private enum class Late { NOTHING, OPEN, DECODE }

    /**
     * Shows [strip], Turns it [turns] times and zooms it to [zoom], then saves it, drops it and
     * restores it, and checks that the same Page is drawn at the viewport's centre and at the same zoom.
     */
    private fun check(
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
        if (zoom != 1f) scope.launch { zoomableState.zoomTo(zoom) }
        waitForIdle()
        assertEquals(COLOURS[turns], colourAtCentre(), "before saving")

        val saved = registry.performSave()
        present = false
        waitForIdle()
        if (late == Late.OPEN) source.hold(ID)
        if (late == Late.DECODE) source.gateDecodes(ID)
        registry = SaveableStateRegistry(saved) { true }
        present = true
        waitForIdle()
        // Drawn once with nothing to show, as a viewer is while its document opens.
        if (late != Late.NOTHING) colourAtCentre()
        source.release(ID)
        source.releaseDecodes(ID)
        waitForIdle()

        assertEquals(COLOURS[turns], colourAtCentre(), "after restoring")
        assertEquals(zoom, zoomableState.contentTransformation.scale.scaleX, ZOOM_TOLERANCE)
    }

    private companion object {
        const val ID = 1L

        val COLOURS = listOf(Color.Red, Color.Green, Color.Blue)
    }
}
