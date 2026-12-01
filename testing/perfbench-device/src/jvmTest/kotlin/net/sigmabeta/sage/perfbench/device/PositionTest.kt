package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PositionTest {
    private val labels = listOf(Label("b", 110, 250), Label("a", 100, 200))

    @Test
    fun positionIsOffsetFromOriginAndSorted() {
        assertEquals(listOf("a@0,100", "b@10,150"), positionOf(100, 100, labels))
    }

    @Test
    fun equalPositionsReturn() {
        val start = positionOf(0, 0, labels)
        checkReturned("the list", start, positionOf(0, 0, labels), "after cycle 1")
    }

    @Test
    fun movedPositionFailsNamingTheDifference() {
        val start = positionOf(0, 0, labels)
        val now = positionOf(0, 0, listOf(Label("a", 100, 204), Label("b", 110, 250)))
        val failure = assertFailsWith<IllegalStateException> { checkReturned("the list", start, now, "after cycle 2") }
        assertTrue("the list did not return" in failure.message.orEmpty())
        assertTrue("a@100,204" in failure.message.orEmpty())
        assertTrue("a@100,200" in failure.message.orEmpty())
    }

    @Test
    fun emptyScrollerCannotBeLocated() {
        assertFailsWith<IllegalStateException> { positionOf(0, 0, emptyList()) }
    }
}
