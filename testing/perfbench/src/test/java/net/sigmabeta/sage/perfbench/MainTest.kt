package net.sigmabeta.sage.perfbench

import java.nio.file.Files
import org.junit.Assert.assertTrue
import org.junit.Test

class MainTest {
    @Test
    fun `no command, help and -h print the usage`() {
        listOf(emptyArray(), arrayOf("help"), arrayOf("--help"), arrayOf("-h")).forEach { args ->
            assertTrue(captured { main(args) }.startsWith("perfbench — performance benchmark results"))
        }
    }

    @Test
    fun `an unknown command is named and followed by the usage`() {
        val output = captured { main(arrayOf("label")) }

        assertTrue(output.startsWith("Unknown command: label"))
        assertTrue(output.contains("Usage:"))
    }

    @Test
    fun `diff runs the comparison`() {
        val a = tempResult(10.0)
        val b = tempResult(10.0)

        val output = captured { main(arrayOf("diff", "--a", a.path, "--b", b.path)) }

        assertTrue(output.contains("verdict: held"))
    }

    @Test
    fun `baseline runs the merge`() {
        val out = Files.createTempDirectory("perfbench-main").resolve("baseline.json").toFile()
        val a = tempResult(10.0)

        val output = captured { main(arrayOf("baseline", "--runs", a.path, "--out", out.path)) }

        assertTrue(output.startsWith("Baseline: median of 1 recording(s)"))
        assertTrue(out.exists())
    }
}
