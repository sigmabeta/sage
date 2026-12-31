package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.pdf.PdfPageRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Ranges of one file as documents in a strip. The source is a fake that opens the range it is asked for. */
@OptIn(ExperimentalTestApi::class)
class DocumentStripPageRangeUiTest {
    /** Every range opened, in order. */
    private val opened = mutableListOf<PdfPageRange?>()

    private val source = DocumentRegionDecoderSource { config ->
        val range = config.pageRange
        opened += range
        FlatColourDecoder(pageCount = if (range == null) FILE_PAGES else range.last - range.first + 1)
    }

    /** [range] of file 1, hinted at one Page. */
    private fun tune(key: Long, range: PdfPageRange): StripDocument {
        val file = document(id = 1, pages = 1)
        return file.copy(key = key, config = file.config.copy(pageRange = range))
    }

    private var documents by mutableStateOf(emptyList<StripDocument>())
    private lateinit var state: DocumentStripState

    private fun ComposeUiTest.show(vararg tunes: StripDocument) {
        documents = tunes.toList()
        setTestContent {
            state = rememberDocumentStripState(tunes.first().key, initialPage = 0, onFocusedChange = { _, _ -> })
            Box(Modifier.viewport(300.dp, 500.dp)) {
                DocumentStrip(
                    state = state,
                    documents = documents,
                    source = source,
                    onTap = {},
                    modifier = Modifier.fillMaxSize(),
                    pageDescription = { key, page -> describe(key, page) },
                )
            }
        }
        waitForIdle()
    }

    @Test
    fun `overlapping ranges of one file are separate documents that turns cross`() = runComposeUiTest {
        show(tune(10, PdfPageRange(300, 301)), tune(11, PdfPageRange(301, 303)))

        assertEquals(setOf<PdfPageRange?>(PdfPageRange(300, 301), PdfPageRange(301, 303)), opened.toSet())
        onAllNodesWithContentDescription(describe(10L, 1)).assertCountEquals(1)
        onAllNodesWithContentDescription(describe(10L, 2)).assertCountEquals(0)

        val visited = List(4) {
            press(Key.DirectionRight)
            state.focused
        }

        val expected = listOf(StripFocus(10L, 1), StripFocus(11L, 0), StripFocus(11L, 1), StripFocus(11L, 2))
        assertEquals<List<StripFocus?>>(expected, visited)
        assertFalse(state.canTurnForward, "the strip ends with the range, not the file")
    }

    @Test
    fun `another range under the same key replaces what the strip shows`() = runComposeUiTest {
        show(tune(10, PdfPageRange(300, 301)))

        documents = listOf(tune(10, PdfPageRange(300, 303)))
        waitForIdle()

        assertEquals<List<PdfPageRange?>>(listOf(PdfPageRange(300, 301), PdfPageRange(300, 303)), opened)
        onAllNodesWithContentDescription(describe(10L, 3)).assertCountEquals(1)
    }

    private companion object {
        const val FILE_PAGES = 512
    }
}
