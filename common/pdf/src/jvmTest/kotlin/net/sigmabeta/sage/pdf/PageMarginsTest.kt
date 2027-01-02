package net.sigmabeta.sage.pdf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** One trim for all of a document's Pages. */
class PageMarginsTest {
    @Test
    fun `each side is the least that any Page allows`() {
        val pages = listOf(PageMargins(0.1f, 0.2f, 0.1f, 0.05f), PageMargins(0.15f, 0.1f, 0.02f, 0.2f))
        assertEquals(PageMargins(0.1f, 0.1f, 0.02f, 0.05f), sharedMargins(pages))
    }

    @Test
    fun `blank Pages do not count`() {
        val inked = PageMargins(0.1f, 0.2f, 0.1f, 0.05f)
        assertEquals(inked, sharedMargins(listOf(null, inked, null)))
        assertEquals(PageMargins.None, sharedMargins(listOf(null, null)))
        assertEquals(PageMargins.None, sharedMargins(emptyList()))
    }

    @Test
    fun `at least half of each side is kept`() {
        val title = PageMargins(0.2f, 0.1f, 0.2f, 0.8f)
        val shared = sharedMargins(listOf(title))
        assertEquals(0.5f, shared.keptHeight, 0.002f)
        assertEquals(title.left, shared.left)
        // Both ends give way alike, and neither is trimmed more than it was.
        assertEquals(0.1f / 0.9f / 2, shared.top, 0.002f)
    }

    @Test
    fun `a trimmed Page has the aspect of what is kept`() {
        assertEquals(1.5f, PageMargins(0.1f, 0.2f, 0.1f, 0.2f).trimmedAspect(pageAspect = 1.125f), 0.0001f)
        assertEquals(0.77f, PageMargins.None.trimmedAspect(0.77f))
    }

    @Test
    fun `margins that leave nothing are refused`() {
        assertFailsWith<IllegalArgumentException> { PageMargins(0.5f, 0f, 0.5f, 0f) }
        assertFailsWith<IllegalArgumentException> { PageMargins(-0.1f, 0f, 0f, 0f) }
    }
}
