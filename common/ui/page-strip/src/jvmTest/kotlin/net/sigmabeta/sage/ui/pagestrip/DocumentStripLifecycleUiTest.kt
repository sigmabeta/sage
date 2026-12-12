package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** When the document strip opens and closes its documents, and what it never leaks. */
@OptIn(ExperimentalTestApi::class)
class DocumentStripLifecycleUiTest {
    private val three = listOf(document(1), document(2), document(3))

    @Test
    fun `a document that opens after leaving the strip is closed`() = runComposeUiTest {
        val source = FakeSource().apply { holdThroughCancellation(3L) }
        val strip = showDocumentStrip(three, initialKey = 2L, initialPage = 0, source = source)

        strip.documents = listOf(document(1), document(2))
        waitForIdle()
        source.release(3L)
        waitForIdle()

        assertEquals(source.opened.count { it == 3L }, source.closed.count { it == 3L })
        assertFalse(3L in source.openNow)
    }
}
