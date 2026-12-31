@file:OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.EventDispatcher
import net.sigmabeta.sage.appcomm.EventSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.images.PdfSize
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.PdfConfigById
import net.sigmabeta.sage.ui.pagestrip.StripDocument
import net.sigmabeta.sage.ui.pagestrip.rememberDocumentStripState
import net.sigmabeta.sage.ui.pagestrip.rememberPageStripState
import net.sigmabeta.sage.wakelocks.NoopWakeLockManager

/** A viewer as an app wires it: its controls, the app's bars and one event bus, on a clock the test moves. */
internal class TestViewer : ActionSink {
    private val clock = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(clock)
    val bus = TestBus()
    val bars = UiChromeVisibility(bus).also(bus::addEventSink)
    val actions = mutableListOf<SageAction>()
    var focusedPage = 0

    /** The ids of the documents a test's source was asked to open, in order. */
    val opens = mutableListOf<Long>()

    val controls = ViewerControls(
        scope = CoroutineScope(dispatcher),
        dispatchers = SageDispatchers(dispatcher, dispatcher, dispatcher, dispatcher),
        wakeLockManager = NoopWakeLockManager(),
        keepScreenOn = flowOf(true),
        sendEvent = bus.sendEvent,
        ownsRoute = { it == "viewer" },
    ).also { bus.addEventSink(it::handleEvent) }

    override fun sendAction(action: SageAction) {
        actions += action
        controls.handleAction(action)
    }

    /** Moves the controls' clock, and lets the UI follow. */
    fun pass(ui: ComposeUiTest, millis: Long) {
        ui.runOnIdle {
            clock.advanceTimeBy(millis)
            clock.runCurrent()
        }
        ui.mainClock.advanceTimeBy(FADE_MS)
        ui.waitForIdle()
    }

    inline fun <reified T : ViewerAction> sent(): List<T> = actions.filterIsInstance<T>()

    private companion object {
        const val FADE_MS = 1_000L
    }
}

internal class TestBus : EventDispatcher {
    private val sinks = mutableListOf<EventSink>()

    override val sendEvent: (SageEvent) -> Unit = { event -> sinks.toList().forEach { it.sendEvent(event) } }

    override fun addEventSink(sink: EventSink) {
        sinks += sink
    }

    override fun removeEventSink(sink: EventSink) {
        sinks -= sink
    }
}

/** The two ways to show Pages, each with the same four grey Pages: the controls work alike over both. */
internal enum class StripKind { ONE_DOCUMENT, SEVERAL_DOCUMENTS }

@Composable
internal fun BoxScope.TestStrip(
    kind: StripKind,
    viewer: TestViewer,
    initialPage: Int = 0,
    scrollFreely: Boolean = false,
    turnButtons: TurnButtonOptions = TurnButtonOptions(),
) {
    val controls by viewer.controls.state.collectAsState()
    when (kind) {
        StripKind.ONE_DOCUMENT -> ViewerPageStrip(
            state = rememberPageStripState(initialPage, onFocusedPageChange = { viewer.focusedPage = it }),
            decoder = remember { GreyPages(PAGES) },
            controls = controls,
            actionSink = viewer,
            scrollFreelyInPortrait = scrollFreely,
            turnButtons = turnButtons,
        )

        StripKind.SEVERAL_DOCUMENTS -> ViewerDocumentStrip(
            state = rememberDocumentStripState(
                initialKey = initialPage / 2,
                initialPage = initialPage % 2,
                onFocusedChange = { key, page -> viewer.focusedPage = key as Int * 2 + page },
            ),
            documents = remember { List(PAGES / 2) { StripDocument(it, config(it), 2, GreyPages.ASPECT) } },
            source = { GreyPages(2) },
            controls = controls,
            actionSink = viewer,
            scrollFreelyInPortrait = scrollFreely,
            pageDescription = { key, page -> "page ${key as Int * 2 + page + 1}" },
            turnButtons = turnButtons,
            gap = 0.dp,
        )
    }
}

/** Shows a resumed viewer of [size] with [content] in it, on 0-based [initialPage]. */
internal fun ComposeUiTest.showViewer(
    size: DpSize = LANDSCAPE,
    initialPage: Int = 0,
    content: @Composable BoxScope.(TestViewer) -> Unit,
): TestViewer {
    val viewer = TestViewer()
    viewer.focusedPage = initialPage
    setContent {
        MaterialTheme {
            Box(Modifier.size(size).testTag(VIEWPORT)) {
                ViewerSurface(viewer) { content(viewer) }
            }
        }
    }
    waitForIdle()
    runOnIdle { viewer.sendAction(SageAction.Resume) }
    waitForIdle()
    return viewer
}

/** A document of [pageCount] flat grey portrait Pages. */
internal class GreyPages(override val pageCount: Int) : DocumentRegionDecoder {
    override val pageAspectRatio = ASPECT
    override val imageSize = IntSize(pageCount * PAGE_WIDTH, PAGE_HEIGHT)

    override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
        val bitmap = ImageBitmap(maxOf(1, region.width / sampleSize), maxOf(1, region.height / sampleSize))
        val whole = Rect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
        Canvas(bitmap).drawRect(whole, Paint().apply { color = Color.Gray })
        return bitmap
    }

    override fun close() = Unit

    companion object {
        private const val PAGE_WIDTH = 1500
        private const val PAGE_HEIGHT = 2000
        const val ASPECT = PAGE_WIDTH / PAGE_HEIGHT.toFloat()
    }
}

internal fun config(id: Int) =
    PdfConfigById(documentId = id.toLong(), pageNumber = null, isAltSelected = false, pdfSize = PdfSize.FILL)

internal const val VIEWPORT = "viewport"
internal const val PAGES = 4

/** One whole Page fits at a time, with parts of its neighbours beside it. */
internal val LANDSCAPE = DpSize(400.dp, 300.dp)

/** One Page fills the width. */
internal val PORTRAIT = DpSize(300.dp, 500.dp)
