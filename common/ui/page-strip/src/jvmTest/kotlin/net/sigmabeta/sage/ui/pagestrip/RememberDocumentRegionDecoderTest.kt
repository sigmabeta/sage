package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.images.PdfSize
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.DocumentRegionDecoderFactory
import net.sigmabeta.sage.pdf.PdfConfigById
import net.sigmabeta.sage.pdf.PdfFile
import net.sigmabeta.sage.pdf.PdfFileSource
import okio.Path
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class RememberDocumentRegionDecoderTest {
    private class ClosingDecoder(inner: DocumentRegionDecoder) : DocumentRegionDecoder by inner {
        var closed = false

        override fun close() {
            closed = true
        }
    }

    private class RecordingFactory : DocumentRegionDecoderFactory(LOCAL_FILE) {
        val opened = mutableListOf<ClosingDecoder>()

        override suspend fun openFile(path: Path, scale: Float): DocumentRegionDecoder =
            ClosingDecoder(FlatColourDecoder()).also { opened += it }
    }

    private companion object {
        val LOCAL_FILE = PdfFileSource { PdfFile("doc.pdf".toPath(), fromNetwork = false) }
    }

    private val config = PdfConfigById(documentId = 7, pageNumber = null, isAltSelected = false, pdfSize = PdfSize.FILL)

    @Test
    fun `the decoder opens for the config and closes when it leaves the composition`() = runComposeUiTest {
        val factory = RecordingFactory()
        var shown by mutableStateOf(true)
        var remembered: DecoderState? = null
        setContent {
            if (shown) remembered = rememberDocumentRegionDecoder(factory, config)
        }
        waitForIdle()

        assertEquals(1, factory.opened.size)
        assertEquals(DecoderState.Ready(factory.opened.single()), remembered)

        shown = false
        waitForIdle()

        assertTrue(factory.opened.single().closed)
    }

    @Test
    fun `a new config closes the old decoder and opens a new one`() = runComposeUiTest {
        val factory = RecordingFactory()
        var current by mutableStateOf(config)
        var remembered: DecoderState? = null
        setContent { remembered = rememberDocumentRegionDecoder(factory, current) }
        waitForIdle()

        current = config.copy(documentId = 8)
        waitForIdle()

        assertEquals(2, factory.opened.size)
        assertTrue(factory.opened.first().closed)
        assertEquals(DecoderState.Ready(factory.opened.last()), remembered)
    }

    @Test
    fun `there is no decoder until it opens`() = runComposeUiTest {
        mainClock.autoAdvance = false
        var remembered: DecoderState? = null
        setContent { remembered = rememberDocumentRegionDecoder(RecordingFactory(), config) }

        assertEquals(DecoderState.Loading, remembered)
    }

    @Test
    fun `a failure to open is reported, not thrown`() = runComposeUiTest {
        val broken = IllegalStateException("No network.")
        val factory = object : DocumentRegionDecoderFactory(LOCAL_FILE) {
            override suspend fun openFile(path: Path, scale: Float): DocumentRegionDecoder = throw broken
        }
        var remembered: DecoderState? = null
        setContent { remembered = rememberDocumentRegionDecoder(factory, config) }
        waitForIdle()

        assertEquals(DecoderState.Failed(broken), remembered)
    }
}
