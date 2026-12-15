package net.sigmabeta.sage.logging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JvmHatchetTest {
    private val lines = mutableListOf<Triple<Int, String?, String>>()
    private var stackWalks = 0

    private inner class Recording(
        enabled: Boolean = true,
        fallbackTag: String = "FALLBACK",
        stackOf: (Throwable) -> Array<StackTraceElement> = Throwable::getStackTrace,
    ) : StackTagHatchet(
        enabled,
        fallbackTag,
        {
            stackWalks++
            stackOf(it)
        },
    ) {
        override fun write(severity: Int, tag: String?, line: String) {
            lines += Triple(severity, tag, line)
        }
    }

    @Test
    fun `tag is the caller when logging through a direct subclass`() {
        val hatchet = Recording()
        hatchet.e("boom")
        assertEquals("JvmHatchetTest", hatchet.recentErrors.single().tag)
        assertEquals("JvmHatchetTest".padEnd(16), lines.single().second)
    }

    @Test
    fun `tag is the caller when logging through an anonymous subclass of an open subclass`() {
        val hatchet = object : JvmHatchet("X") {}
        hatchet.e("boom")
        assertEquals("JvmHatchetTest", hatchet.recentErrors.single().tag)
    }

    @Test
    fun `tag skips a nested subclass of the app and its own nested classes`() {
        val hatchet = AppHatchet()
        hatchet.logViaNested("boom")
        assertEquals("JvmHatchetTest", hatchet.recentErrors.single().tag)
    }

    class AppHatchet : JvmHatchet("APP") {
        fun logViaNested(message: String) {
            val nested = object : Runnable {
                override fun run() = e(message)
            }
            nested.run()
        }
    }

    @Test
    fun `tag skips a decorating hatchet`() {
        val recording = Recording()
        val hatchet: Hatchet = DelegatingHatchet(recording)
        hatchet.e("boom")
        assertEquals("JvmHatchetTest", recording.recentErrors.single().tag)
        assertEquals("JvmHatchetTest".padEnd(16), lines.single().second)
    }

    @Test
    fun `tag skips chained decorating hatchets`() {
        val recording = Recording()
        val hatchet: Hatchet = DelegatingHatchet(DelegatingHatchet(recording))
        hatchet.e("boom")
        assertEquals("JvmHatchetTest", recording.recentErrors.single().tag)
        assertEquals("JvmHatchetTest".padEnd(16), lines.single().second)
    }

    @Test
    fun `tag skips nested classes of a decorating hatchet`() {
        val recording = Recording()
        val hatchet = NestedLoggingHatchet(recording)
        hatchet.logViaNested("boom")
        assertEquals("JvmHatchetTest", recording.recentErrors.single().tag)
        assertEquals("JvmHatchetTest".padEnd(16), lines.single().second)
    }

    private class DelegatingHatchet(delegate: Hatchet) : Hatchet by delegate

    private class NestedLoggingHatchet(private val delegate: Hatchet) : Hatchet by delegate {
        fun logViaNested(message: String) {
            val nested = object : Runnable {
                override fun run() = e(message)
            }
            nested.run()
        }
    }

    @Test
    fun `class names are stripped of anonymous suffixes`() {
        val hatchet = Recording()
        Runnable { hatchet.e("boom") }.run()
        assertEquals("JvmHatchetTest", hatchet.recentErrors.single().tag)
    }

    @Test
    fun `fallback tag is recorded and printed when the stack has no caller frame`() {
        val hatchet = Recording(fallbackTag = "FALLBACK", stackOf = { emptyArray() })
        hatchet.e("boom")
        assertEquals("FALLBACK", hatchet.recentErrors.single().tag)
        assertEquals(null, lines.single().second)
    }

    @Test
    fun `jvm hatchet pads its fallback tag and records the raw one`() {
        val hatchet = JvmHatchet("APP", enabled = true, stackOf = { emptyArray() })
        val captured = java.io.ByteArrayOutputStream()
        val original = System.err
        System.setErr(java.io.PrintStream(captured, true))
        try {
            hatchet.e("boom")
        } finally {
            System.setErr(original)
        }
        assertEquals("APP", hatchet.recentErrors.single().tag)
        assertTrue(captured.toString().startsWith("E/" + "APP".padEnd(16) + ": "))
    }

    @Test
    fun `body carries the thread name and the entry records the real thread`() {
        val hatchet = Recording()
        val name = Thread.currentThread().name
        hatchet.e("boom")
        assertTrue(lines.single().third.endsWith("|| boom"))
        assertEquals(name, hatchet.recentErrors.single().thread)
    }

    @Test
    fun `disabled hatchet writes nothing and only walks the stack for errors`() {
        val hatchet = Recording(enabled = false)
        hatchet.v("a")
        hatchet.w("b")
        assertEquals(0, stackWalks)
        hatchet.e("c")
        assertTrue(lines.isEmpty())
        assertEquals(listOf("c"), hatchet.recentErrors.map { it.message })
    }

    @Test
    fun `only errors and above are recorded`() {
        val hatchet = Recording()
        hatchet.w("w")
        hatchet.log(Severity.ERROR, "e")
        hatchet.log(Severity.ASSERT, "a")
        assertEquals(listOf("e", "a"), hatchet.recentErrors.map { it.message })
    }
}
