package net.sigmabeta.sage.android.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidHatchetTest {
    private val lines = mutableListOf<String>()
    private var stackWalks = 0

    private fun hatchet(enabled: Boolean) = AndroidHatchet(
        enabled = enabled,
        fallbackTag = "Sample",
        output = { _, _, line -> lines += line },
        stackOf = {
            stackWalks++
            it.stackTrace
        },
    )

    @Test
    fun `disabled hatchet still records errors`() {
        val hatchet = hatchet(enabled = false)

        hatchet.e("boom")

        assertEquals(listOf("boom"), hatchet.recentErrors.map { it.message })
        assertEquals("AndroidHatchetTest", hatchet.recentErrors.single().tag)
    }

    @Test
    fun `an error with no caller frame is recorded under the fallback tag`() {
        val hatchet = AndroidHatchet(enabled = false, "Sample", output = { _, _, _ -> }, stackOf = { emptyArray() })

        hatchet.e("boom")

        assertEquals("Sample", hatchet.recentErrors.single().tag)
    }

    @Test
    fun `disabled hatchet emits nothing`() {
        val hatchet = hatchet(enabled = false)

        hatchet.v("a")
        hatchet.d("b")
        hatchet.i("c")
        hatchet.w("d")
        hatchet.e("e")

        assertTrue(lines.isEmpty())
    }

    @Test
    fun `disabled hatchet does not walk the stack for severities it does not record`() {
        val hatchet = hatchet(enabled = false)

        hatchet.v("a")
        hatchet.d("b")
        hatchet.i("c")
        hatchet.w("d")

        assertEquals(0, stackWalks)
        assertTrue(hatchet.recentErrors.isEmpty())
    }

    @Test
    fun `enabled hatchet emits and records errors`() {
        val hatchet = hatchet(enabled = true)

        hatchet.d("hello")
        hatchet.e("boom")

        assertEquals(2, lines.size)
        assertTrue(lines[1].endsWith("|| boom"))
        assertEquals(listOf("boom"), hatchet.recentErrors.map { it.message })
    }
}
