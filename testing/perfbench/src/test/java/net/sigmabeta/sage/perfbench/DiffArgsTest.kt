package net.sigmabeta.sage.perfbench

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffArgsTest {
    @Test
    fun `parses the required run paths and defaults json off`() {
        val args = parseDiffArgs(listOf("--a", "/tmp/a.json", "--b", "/tmp/b.json"))

        assertEquals(File("/tmp/a.json"), args.baseline)
        assertEquals(File("/tmp/b.json"), args.current)
        assertFalse(args.json)
    }

    @Test
    fun `parses the json flag`() {
        assertTrue(parseDiffArgs(listOf("--a", "a", "--b", "b", "--json")).json)
    }

    @Test
    fun `rejects a missing or valueless run path`() {
        assertThrows(IllegalArgumentException::class.java) { parseDiffArgs(listOf("--a", "a")) }
        assertThrows(IllegalArgumentException::class.java) { parseDiffArgs(listOf("--a", "--b", "b")) }
    }

    @Test
    fun `rejects an unknown option`() {
        assertThrows(IllegalArgumentException::class.java) {
            parseDiffArgs(listOf("--a", "a", "--b", "b", "--verbose"))
        }
    }

    @Test
    fun `threshold defaults to 0_95 and can be set`() {
        assertEquals(0.95, parseDiffArgs(listOf("--a", "a", "--b", "b")).threshold, 0.0)
        assertEquals(0.9, parseDiffArgs(listOf("--a", "a", "--b", "b", "--threshold", "0.9")).threshold, 0.0)
    }

    @Test
    fun `rejects a threshold that is not a positive number`() {
        listOf("0", "-1", "abc", "NaN").forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) {
                parseDiffArgs(listOf("--a", "a", "--b", "b", "--threshold", bad))
            }
        }
    }

    @Test
    fun `parses the file outputs for scripts`() {
        val args = parseDiffArgs(listOf("--a", "a", "--b", "b", "--out", "r.json", "--refusal-out", "why.txt"))

        assertEquals(File("r.json"), args.outFile)
        assertEquals(File("why.txt"), args.refusalFile)
        assertEquals(null, parseDiffArgs(listOf("--a", "a", "--b", "b")).outFile)
    }
}
