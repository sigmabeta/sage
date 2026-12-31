@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.ui.pagestrip.StripDocument
import net.sigmabeta.sage.ui.pagestrip.rememberDocumentStripState
import net.sigmabeta.sage.ui.pagestrip.rememberPageStripState
import net.sigmabeta.sage.ui.paper.PagePaper
import net.sigmabeta.sage.ui.paper.PagePaperDecoder
import net.sigmabeta.sage.ui.paper.PagePaperSource
import kotlin.test.Test
import kotlin.test.assertTrue

/** Typeset Pages, which bring no paper of their own, on the viewer's black surface. */
class ViewerPaperUiTest {
    /** The contrast ratio, from 1 (none) to 21, between the ink and the blank part of the Page shown. */
    private fun ComposeUiTest.inkContrast(): Float {
        val pixels = onNodeWithTag(VIEWPORT).captureToImage().toPixelMap()
        val ink = pixels[pixels.width / 2, pixels.height / 2].luminance()
        val blank = pixels[pixels.width / 2, pixels.height / 5].luminance()
        return (maxOf(ink, blank) + FLARE) / (minOf(ink, blank) + FLARE)
    }

    private fun assertLegible(strip: @Composable BoxScope.(TestViewer, PagePaper) -> Unit) =
        PagePaper.entries.forEach { paper ->
            runComposeUiTest {
                showViewer(size = PORTRAIT) { strip(it, paper) }
                val contrast = inkContrast()
                assertTrue(contrast >= LEGIBLE, "$paper: the ink has a contrast of only $contrast")
            }
        }

    @Test
    fun `ink on a transparent Page is legible in a page strip`() = assertLegible { viewer, paper ->
        ViewerPageStrip(
            state = rememberPageStripState(0, onFocusedPageChange = {}),
            decoder = remember { PagePaperDecoder(TypesetPage(), paper, Dispatchers.Unconfined) },
            controls = ViewerControlsState(),
            actionSink = viewer,
        )
    }

    @Test
    fun `ink on a transparent Page is legible in a document strip`() = assertLegible { viewer, paper ->
        ViewerDocumentStrip(
            state = rememberDocumentStripState(0, 0, onFocusedChange = { _, _ -> }),
            documents = remember { listOf(StripDocument(0, config(0), 1, TypesetPage.ASPECT)) },
            source = remember { PagePaperSource({ TypesetPage() }, paper, Dispatchers.Unconfined) },
            controls = ViewerControlsState(),
            actionSink = viewer,
        )
    }

    private companion object {
        /** What the contrast ratio adds to each luminance, and the least ratio text needs (WCAG 2, AA). */
        const val FLARE = 0.05f
        const val LEGIBLE = 4.5f
    }
}

/** One Page as SAGE's PDF decoders draw it: a black band across its middle, and transparent elsewhere. */
private class TypesetPage : DocumentRegionDecoder {
    override val pageCount = 1
    override val pageAspectRatio = ASPECT
    override val imageSize = IntSize(PAGE_WIDTH, PAGE_HEIGHT)

    override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
        val bitmap = ImageBitmap(maxOf(1, region.width / sampleSize), maxOf(1, region.height / sampleSize))
        val top = (BAND_TOP - region.top) / sampleSize
        val bottom = (BAND_BOTTOM - region.top) / sampleSize
        Canvas(bitmap).drawRect(Rect(0f, top, bitmap.width.toFloat(), bottom), Paint().apply { color = Color.Black })
        return bitmap
    }

    override fun close() = Unit

    companion object {
        private const val PAGE_WIDTH = 1500
        private const val PAGE_HEIGHT = 2000
        private const val BAND_TOP = 900f
        private const val BAND_BOTTOM = 1100f
        const val ASPECT = PAGE_WIDTH / PAGE_HEIGHT.toFloat()
    }
}
