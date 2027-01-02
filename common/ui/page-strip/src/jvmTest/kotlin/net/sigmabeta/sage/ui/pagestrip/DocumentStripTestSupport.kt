@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.sigmabeta.sage.images.PdfSize
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.pdf.PageMargins
import net.sigmabeta.sage.pdf.PdfConfigById
import java.io.IOException
import kotlin.math.abs

// Helpers shared by the document strip's desktop UI tests.

/** The aspect of a [FlatColourDecoder]'s default Page, used as every document's hint unless a test says. */
internal const val FLAT_ASPECT = 2000f / 2600f

/** A document keyed [id] whose hints are [pages] Pages of [aspect]. */
internal fun document(id: Long, pages: Int = 3, aspect: Float = FLAT_ASPECT) = StripDocument(
    key = id,
    config = PdfConfigById(documentId = id, pageNumber = null, isAltSelected = false, pdfSize = PdfSize.FILL),
    pageCount = pages,
    pageAspectHint = aspect,
)

/**
 * Opens a flat-colour document per id, as [decoderFor] makes it, and counts what it opens and closes.
 * A document can be made to fail ([failing]) or to wait until released ([hold]).
 */
internal class FakeSource(
    private val decoderFor: (Long) -> DocumentRegionDecoder = { FlatColourDecoder(pageCount = 3) },
) : DocumentRegionDecoderSource {
    /** Every attempt to open, in order, including failed ones. */
    val attempts = mutableListOf<Long>()

    /** Every document opened, in order. */
    val opened = mutableListOf<Long>()

    /** Every document closed, in order. */
    val closed = mutableListOf<Long>()

    /** The most documents open at once so far. */
    var mostOpen = 0
        private set

    /** Documents whose open fails. */
    val failing = mutableSetOf<Long>()

    /** What the open of a [failing] document throws. */
    var failure: (Long) -> Throwable = { IOException("document $it is unavailable") }

    private val holds = mutableMapOf<Long, CompletableDeferred<Unit>>()

    /** Documents whose decodes wait, ignoring cancellation as a blocking render does, until [releaseDecodes]. */
    private val decodeGates = mutableMapOf<Long, CompletableDeferred<Unit>>()

    /** Decodes running now, per document. */
    private val decoding = mutableMapOf<Long, Int>()

    /** How many of [id]'s decodes are running now. */
    fun decodingNow(id: Long): Int = decoding[id] ?: 0

    /** Documents closed while one of their decodes was still running. */
    val closedMidDecode = mutableListOf<Long>()

    fun gateDecodes(id: Long) {
        decodeGates[id] = CompletableDeferred()
    }

    fun releaseDecodes(id: Long) {
        decodeGates.remove(id)?.complete(Unit)
    }

    /** Documents whose open, once started, ignores cancellation until released, as a blocking open does. */
    private val stubborn = mutableSetOf<Long>()

    /** The documents open now. */
    val openNow: List<Long>
        get() = opened.toMutableList().apply { closed.forEach { remove(it) } }

    /** Makes the next open of [id] wait until [release]. */
    fun hold(id: Long) {
        holds[id] = CompletableDeferred()
    }

    /** As [hold], but the open carries on through a cancellation and returns its decoder anyway. */
    fun holdThroughCancellation(id: Long) {
        hold(id)
        stubborn += id
    }

    fun release(id: Long) {
        holds.remove(id)?.complete(Unit)
    }

    override suspend fun open(config: PdfConfigById): DocumentRegionDecoder {
        val id = config.documentId
        attempts += id
        val hold = holds[id]
        if (id in stubborn) withContext(NonCancellable) { hold?.await() } else hold?.await()
        if (id in failing) throw failure(id)
        opened += id
        mostOpen = maxOf(mostOpen, openNow.size)
        val decoder = decoderFor(id)
        return object : DocumentRegionDecoder by decoder {
            override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
                decoding[id] = (decoding[id] ?: 0) + 1
                try {
                    decodeGates[id]?.let { gate -> withContext(NonCancellable) { gate.await() } }
                    return decoder.decodeRegion(region, sampleSize)
                } finally {
                    decoding[id] = decoding.getValue(id) - 1
                }
            }

            override fun close() {
                if ((decoding[id] ?: 0) > 0) closedMidDecode += id
                closed += id
            }
        }
    }
}

/** A [DocumentStrip] on screen, with what the test changes and what it records. */
internal class DocStrip(val source: FakeSource, documents: List<StripDocument>, width: Dp, height: Dp) {
    lateinit var state: DocumentStripState
    lateinit var scope: CoroutineScope
    var documents by mutableStateOf(documents)
    var width by mutableStateOf(width)
    var height by mutableStateOf(height)
    var shown by mutableStateOf(true)
    val focusChanges = mutableStateListOf<StripFocus>()

    /** Focus notices that arrived while the strip was being measured. */
    val focusChangesInMeasure = mutableListOf<StripFocus>()

    /** How many times the strip said the reader moved it. */
    var moves = 0

    /** The margins the strip said it found, by document. */
    val marginsFound = mutableStateMapOf<Any, PageMargins>()

    /** What each document's placeholder was last drawn with. */
    val placeholders = mutableStateMapOf<Any, DecoderState>()
}

internal fun ComposeUiTest.showDocumentStrip(
    documents: List<StripDocument>,
    initialKey: Any,
    initialPage: Int,
    source: FakeSource = FakeSource(),
    width: Dp = 300.dp,
    height: Dp = 500.dp,
): DocStrip {
    val strip = DocStrip(source, documents, width, height)
    setTestContent { DocumentStripContent(strip, initialKey, initialPage) }
    waitForIdle()
    return strip
}

/** [strip] on screen, opening on [initialPage] of [initialKey], for any way of setting content. */
@Composable
internal fun DocumentStripContent(strip: DocStrip, initialKey: Any, initialPage: Int) {
    run {
        strip.state = rememberDocumentStripState(
            initialKey,
            initialPage,
            onFocusedChange = { key, page ->
                strip.focusChanges += StripFocus(key, page)
                if (isInMeasure()) strip.focusChangesInMeasure += StripFocus(key, page)
            },
        )
        strip.scope = rememberCoroutineScope()
        Box(Modifier.viewport(strip.width, strip.height)) {
            if (strip.shown) {
                DocumentStrip(
                state = strip.state,
                documents = strip.documents,
                source = strip.source,
                onTap = {},
                modifier = Modifier.fillMaxSize(),
                pageDescription = { key, page -> describe(key, page) },
                onMove = { strip.moves++ },
                onMarginsFound = { key, margins -> strip.marginsFound[key] = margins },
                placeholder = { key, state ->
                    SideEffect { strip.placeholders[key] = state }
                    Box(Modifier.fillMaxSize().testTag(placeholderTag(key)))
                },
            )
            }
        }
    }
}

/** True when called from within the strip's measure pass. */
private fun isInMeasure() = Thread.currentThread().stackTrace.any { it.methodName.startsWith("onMeasured") }

internal fun describe(key: Any, page: Int) = "document $key page ${page + 1}"

internal fun placeholderTag(key: Any) = "placeholder $key"

internal fun ComposeUiTest.pageBounds(key: Any, page: Int): DpRect =
    onNodeWithContentDescription(describe(key, page)).getUnclippedBoundsInRoot()

internal fun ComposeUiTest.viewportBounds(): DpRect = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()

internal fun ComposeUiTest.isFullyVisible(key: Any, page: Int): Boolean = pageBounds(key, page).within(viewportBounds())

/** How far Page [page] of [key] has its centre from the viewport's centre, horizontally. */
internal fun ComposeUiTest.distanceFromCentre(key: Any, page: Int): Dp {
    val viewport = viewportBounds()
    val bounds = pageBounds(key, page)
    return abs(((bounds.left + bounds.right) - (viewport.left + viewport.right)).value / 2).dp
}

/** Where Page [page] of [key] has its centre, horizontally, from the viewport's left edge. */
internal fun ComposeUiTest.centreOnScreen(key: Any, page: Int): Dp {
    val bounds = pageBounds(key, page)
    return (bounds.left + bounds.right) / 2 - viewportBounds().left
}

internal fun ComposeUiTest.zoomIn(strip: DocStrip, factor: Float) {
    strip.scope.launch { strip.state.zoomableState.zoomTo(factor, animationSpec = SnapSpec()) }
    waitForIdle()
}
