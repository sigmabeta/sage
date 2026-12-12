package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test
import kotlin.test.assertEquals

/** [relayout]: where the strip sits when its documents change under the same viewport. */
class DocumentStripRelayoutTest {
    private val portrait = 0.75f

    /** Wide: a 900 x 400 viewport holds three 300-wide portrait Pages. */
    private fun wide(vararg pageCounts: Int, aspect: Float = portrait) = DocumentStripLayout(
        documents = pageCounts.map { StripDocumentShape(it, aspect) },
        viewportWidth = 900f,
        viewportHeight = 400f,
        gap = 20f,
    )

    @Test
    fun `a document before the focused one growing keeps the focused page's centre on screen`() {
        val old = wide(2, 6)
        val new = wide(5, 6)
        // Document 1 starts at 600 + 20; its second Page at 920 has its centre 1070 - 800 = 270 from the left.
        val result = relayout(old, oldOffset = 800f, PagePosition(1, 1), new, PagePosition(1, 1))

        // Now document 1 starts at 1500 + 20 and the Page's centre is 1970, so 270 from the left at 1700.
        assertEquals(1700f, result.offset, 0.01f)
        assertEquals(PagePosition(1, 1), result.focused)
    }

    @Test
    fun `a document before the focused one being removed keeps the focused page's centre on screen`() {
        val old = wide(2, 6, 3)
        val new = wide(6, 3)
        val result = relayout(old, oldOffset = 800f, PagePosition(1, 1), new, PagePosition(0, 1))

        // Old centre on screen: 920 + 150 - 800 = 270. New Page centre: 300 + 150 = 450.
        assertEquals(180f, result.offset, 0.01f)
    }

    @Test
    fun `a focused page fully visible before stays whole when its width grows`() {
        val old = wide(2, 3)
        // Landscape Pages, 533 wide: centred where the old one was, it would hang off the left edge.
        val new = DocumentStripLayout(
            documents = listOf(StripDocumentShape(2, portrait), StripDocumentShape(3, 4f / 3f)),
            viewportWidth = 900f,
            viewportHeight = 400f,
            gap = 20f,
        )
        val result = relayout(old, oldOffset = 620f, PagePosition(1, 0), new, PagePosition(1, 0))

        assertEquals(new.pageStart(new.globalIndex(PagePosition(1, 0))), result.offset, 0.01f)
    }

    @Test
    fun `a focused page that did not survive is placed`() {
        val old = wide(2, 3)
        val new = wide(2, 3)
        val result = relayout(old, oldOffset = 0f, oldFocused = null, new, PagePosition(1, 2))

        assertEquals(placePage(new, PagePosition(1, 2)), result)
    }

    @Test
    fun `the result is clamped to the strip`() {
        val old = wide(2, 6)
        val new = wide(2, 2)
        // Kept in place, the Page would sit at 800, past the shorter strip's end at 1220 - 900.
        val result = relayout(old, oldOffset = 800f, PagePosition(1, 1), new, PagePosition(1, 1))

        assertEquals(new.stripWidth - new.viewportWidth, result.offset, 0.01f)
    }
}
