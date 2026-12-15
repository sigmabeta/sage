package net.sigmabeta.sage.logging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RecentErrorsRingTest {
    private fun RecentErrors.addMessage(message: String) = add(HatchetError(1L, "t", "th", message))

    @Test
    fun `defaults to a capacity of 16`() {
        val ring = RecentErrors()
        repeat(20) { ring.addMessage("e$it") }
        assertEquals(16, ring.snapshot().size)
    }

    @Test
    fun `evicts the oldest entries first and keeps order`() {
        val ring = RecentErrors(capacity = 3)
        repeat(5) { ring.addMessage("e$it") }
        assertEquals(listOf("e2", "e3", "e4"), ring.snapshot().map { it.message })
    }

    @Test
    fun `holds fewer entries than capacity without padding`() {
        val ring = RecentErrors(capacity = 3)
        assertTrue(ring.snapshot().isEmpty())
        ring.addMessage("only")
        assertEquals(listOf("only"), ring.snapshot().map { it.message })
    }

    @Test
    fun `snapshot is unaffected by later writes`() {
        val ring = RecentErrors(capacity = 3)
        ring.addMessage("a")
        val before = ring.snapshot()
        ring.addMessage("b")
        assertEquals(listOf("a"), before.map { it.message })
    }

    @Test
    fun `record stamps the entry with the current time`() {
        val ring = RecentErrors()
        ring.record(message = "m", tag = "tag", thread = "thr")
        val entry = ring.snapshot().single()
        assertEquals(HatchetError(entry.timestamp, "tag", "thr", "m"), entry)
        assertTrue(entry.timestamp > 0)
    }

    @Test
    fun `capacity must be positive`() {
        assertFailsWith<IllegalArgumentException> { RecentErrors(capacity = 0) }
    }

    @Test
    fun `routed hatchet records errors with its tag and thread and routes every severity`() {
        val routed = mutableListOf<Pair<Int, String>>()
        val hatchet = RoutedHatchet(tag = "T", thread = "main") { severity, message -> routed += severity to message }

        hatchet.v("v")
        hatchet.d("d")
        hatchet.i("i")
        hatchet.w("w")
        hatchet.e("e")
        hatchet.log(Severity.ASSERT, "a")

        val prefix = "main".padEnd(16) + " || "
        assertEquals(
            listOf(
                Severity.VERBOSE to "${prefix}v",
                Severity.DEBUG to "${prefix}d",
                Severity.INFO to "${prefix}i",
                Severity.WARN to "${prefix}w",
                Severity.ERROR to "${prefix}e",
                Severity.ASSERT to "${prefix}a",
            ),
            routed,
        )
        assertEquals(listOf("e", "a"), hatchet.recentErrors.map { it.message })
        assertEquals(listOf("T" to "main", "T" to "main"), hatchet.recentErrors.map { it.tag to it.thread })
    }
}
