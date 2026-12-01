package net.sigmabeta.sage.search

import net.sigmabeta.sage.appcomm.LCE
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchSectionsTest {
    private val boom = IllegalStateException("boom")

    @Test
    fun `sections are settled only when every one has a result or a failure`() {
        assertTrue(allSettled(LCE.Content(listOf(1)), LCE.Error("op", boom), LCE.Content(emptyList<Int>())))
        assertFalse(allSettled(LCE.Content(listOf(1)), LCE.Loading("op")))
        assertFalse(allSettled(LCE.Uninitialized, LCE.Content(listOf(1))))
    }

    @Test
    fun `sections have content when any one has a row`() {
        assertTrue(anyHasContent(LCE.Content(emptyList<Int>()), LCE.Content(listOf(1))))
        assertFalse(anyHasContent(LCE.Content(emptyList<Int>()), LCE.Error("op", boom), LCE.Loading("op")))
    }
}
