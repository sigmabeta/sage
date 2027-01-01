package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import net.sigmabeta.sage.images.PdfSize
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.pdf.DocumentRegionDecoderFactory
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.pdf.PdfConfigById
import net.sigmabeta.sage.pdf.PdfFile
import net.sigmabeta.sage.pdf.PdfFileSource
import net.sigmabeta.sage.pdf.PdfPageRange
import okio.Path
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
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

        override suspend fun openFile(path: Path, scale: Float, pageRange: PdfPageRange?): DocumentRegionDecoder =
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
        val source = DocumentRegionDecoderSource { throw broken }
        var remembered: DecoderState? = null
        setContent { remembered = rememberDocumentRegionDecoder(source, config) }
        waitForIdle()

        val failed = assertIs<DecoderState.Failed>(remembered)
        assertEquals(broken, failed.cause)
    }

    @Test
    fun `an Error while opening is reported too`() = runComposeUiTest {
        val broken = StackOverflowError("The file's pages refer to each other.")
        val source = DocumentRegionDecoderSource { throw broken }
        var remembered: DecoderState? = null
        setContent { remembered = rememberDocumentRegionDecoder(source, config) }
        waitForIdle()

        assertEquals(broken, assertIs<DecoderState.Failed>(remembered).cause)
    }

    @Test
    fun `an open cancelled by leaving the composition is not a failure`() = runComposeUiTest {
        var shown by mutableStateOf(true)
        var outcome: Throwable? = null
        val source = DocumentRegionDecoderSource {
            try {
                awaitCancellation()
            } catch (ended: CancellationException) {
                outcome = ended
                throw ended
            }
        }
        val states = mutableListOf<DecoderState>()
        setContent { if (shown) states += rememberDocumentRegionDecoder(source, config) }
        waitForIdle()
        shown = false
        waitForIdle()

        assertIs<CancellationException>(outcome)
        assertEquals(setOf<DecoderState>(DecoderState.Loading), states.toSet())
    }

    @Test
    fun `retrying a failed open opens the document again`() = runComposeUiTest {
        val factory = RecordingFactory()
        var attempts = 0
        val source = DocumentRegionDecoderSource { config ->
            if (attempts++ == 0) throw IllegalStateException("No network.")
            factory.open(config)
        }
        var remembered: DecoderState? = null
        setContent { remembered = rememberDocumentRegionDecoder(source, config) }
        waitForIdle()
        assertIs<DecoderState.Failed>(remembered).retry()
        waitForIdle()

        assertEquals(2, attempts)
        assertEquals(DecoderState.Ready(factory.opened.single()), remembered)
    }

    @Test
    fun `a retry that fails again is reported as a new failure`() = runComposeUiTest {
        val source = DocumentRegionDecoderSource { throw IllegalStateException("Still no network.") }
        var remembered: DecoderState? = null
        setContent { remembered = rememberDocumentRegionDecoder(source, config) }
        waitForIdle()
        assertIs<DecoderState.Failed>(remembered).retry()
        waitForIdle()

        assertIs<DecoderState.Failed>(remembered)
    }
}
