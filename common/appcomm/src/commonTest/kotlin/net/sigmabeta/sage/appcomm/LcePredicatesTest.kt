package net.sigmabeta.sage.appcomm

import kotlin.test.Test
import kotlin.test.assertEquals

class LcePredicatesTest {
    private data class Case(
        val name: String,
        val state: LCE<List<Int>>,
        val terminal: Boolean,
        val hasContent: Boolean,
    )

    private val cases = listOf(
        Case("Uninitialized", LCE.Uninitialized, terminal = false, hasContent = false),
        Case("Loading", LCE.Loading("op"), terminal = false, hasContent = false),
        Case("Content with rows", LCE.Content(listOf(1)), terminal = true, hasContent = true),
        Case("Content with no rows", LCE.Content(emptyList()), terminal = true, hasContent = false),
        Case("Error", LCE.Error("op", IllegalStateException("boom")), terminal = true, hasContent = false),
    )

    @Test
    fun `isTerminal is true only once a result or a failure has arrived`() {
        cases.forEach { assertEquals(it.terminal, it.state.isTerminal(), it.name) }
    }

    @Test
    fun `hasContent is true only for Content with at least one element`() {
        cases.forEach { assertEquals(it.hasContent, it.state.hasContent(), it.name) }
    }

    @Test
    fun `hasContent covers other collections and sets`() {
        assertEquals(true, LCE.Content(setOf("a")).hasContent())
        assertEquals(false, LCE.Content(emptySet<String>()).hasContent())
    }

    @Test
    fun `isTerminal does not depend on the payload type`() {
        assertEquals(true, LCE.Content("text").isTerminal())
        assertEquals(false, LCE.Loading("op").isTerminal())
    }
}
