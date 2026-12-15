package net.sigmabeta.sage.logging

import kotlin.test.Test
import kotlin.test.assertEquals

class RoutedHatchetTest {
    private val routed = mutableListOf<Pair<Int, String>>()

    private fun hatchet(thread: String) =
        RoutedHatchet(tag = "Tag", thread = thread) { severity, message ->
            routed += severity to message
        }

    @Test
    fun `routed line prefixes the thread name padded to sixteen characters`() {
        val hatchet = hatchet("main")
        hatchet.i("hello")
        assertEquals(listOf(Severity.INFO to "${"main".padEnd(16)} || hello"), routed)
    }

    @Test
    fun `long thread names are center ellipsized in the routed line and recorded raw`() {
        val hatchet = hatchet("0123456789abcdefghij")
        hatchet.e("boom")

        assertEquals(listOf(Severity.ERROR to "0123456...efghij || boom"), routed)
        assertEquals("0123456789abcdefghij", hatchet.recentErrors.single().thread)
        assertEquals("Tag", hatchet.recentErrors.single().tag)
        assertEquals("boom", hatchet.recentErrors.single().message)
    }

    @Test
    fun `every severity gets the prefixed line while only errors are recorded`() {
        val hatchet = hatchet("js")
        val prefix = "js".padEnd(16) + " || "

        hatchet.v("v")
        hatchet.d("d")
        hatchet.i("i")
        hatchet.w("w")
        hatchet.e("e")
        hatchet.log(Severity.ASSERT, "a")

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
    }
}
