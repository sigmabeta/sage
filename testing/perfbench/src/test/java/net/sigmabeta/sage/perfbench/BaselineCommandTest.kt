package net.sigmabeta.sage.perfbench

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BaselineCommandTest {
    private class Exited(val code: Int) : RuntimeException()

    private val exit: (Int) -> Nothing = { throw Exited(it) }

    @Test
    fun `merges the recordings, writes the baseline and prints the spread`() {
        val dir = Files.createTempDirectory("perfbench-baseline").toFile()
        val args = args(dir, tempResult(9.0), tempResult(7.0), tempResult(8.0))

        val output = captured { runBaseline(args, exit) }

        assertTrue(args.outFile.exists())
        assertTrue(output.startsWith("Baseline: median of 3 recording(s)"))
        assertTrue(output.contains("7.00 / 8.00 / 9.00"))
        assertEquals(output + "\n", args.summaryFile!!.readText())
    }

    @Test
    fun `an unreadable recording exits 1 and writes no baseline`() {
        val dir = Files.createTempDirectory("perfbench-baseline").toFile()
        val broken = Files.createTempFile("perfbench", ".json").toFile().apply { writeText("nope") }
        val args = args(dir, tempResult(9.0), broken)

        val message = refused(args)

        assertTrue(message.startsWith("Refusing to merge: "))
        assertFalse(args.outFile.exists())
        assertEquals(message + "\n", args.summaryFile!!.readText())
    }

    @Test
    fun `recordings that cannot be compared exit 1 and write no baseline`() {
        val dir = Files.createTempDirectory("perfbench-baseline").toFile()
        val args = args(dir, tempResult(9.0), tempResult(7.0, scenario = "ui.other"))

        val message = refused(args)

        assertTrue(message.startsWith("Refusing to merge the recordings: scenario set differs"))
        assertFalse(args.outFile.exists())
    }

    @Test
    fun `a recording with an unusable metric is refused naming the scenario`() {
        val dir = Files.createTempDirectory("perfbench-baseline").toFile()
        val args = args(dir, tempResult(9.0), tempResult(0.0))

        val message = refused(args)

        assertTrue(message.contains("ui.home_scroll"))
        assertFalse(args.outFile.exists())
    }

    private fun refused(args: BaselineArgs): String {
        var code = -1
        val output = captured {
            try {
                runBaseline(args, exit)
                fail("expected the command to exit")
            } catch (e: Exited) {
                code = e.code
            }
        }
        assertEquals(1, code)
        return output
    }

    private fun args(dir: File, vararg runs: File) =
        BaselineArgs(runs.toList(), File(dir, "baseline.json"), File(dir, "summary.txt"))
}
