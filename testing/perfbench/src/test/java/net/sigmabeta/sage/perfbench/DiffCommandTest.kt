package net.sigmabeta.sage.perfbench

import java.io.File
import java.nio.file.Files
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffCommandTest {
    @Test
    fun `reads a compatible result file`() {
        val file = tempResult(result(uiP50 = 10.0))

        assertTrue(readResult(file) is ResultRead.Decoded)
    }

    @Test
    fun `turns an unreadable file into a refusal instead of throwing`() {
        val file = Files.createTempFile("perfbench", ".json").toFile().apply { writeText("not json") }

        assertTrue(readResult(file) is ResultRead.Incompatible)
    }

    @Test
    fun `a comparison writes the report file and no refusal file`() {
        val dir = Files.createTempDirectory("perfbench-diff").toFile()
        val args = diffArgs(dir, tempResult(result(10.0)), tempResult(result(10.0)))

        runDiff(args)

        assertTrue(args.outFile!!.readText().contains("\"geometric_mean\""))
        assertFalse(args.refusalFile!!.exists())
    }

    @Test
    fun `a refusal writes its reason and no report file`() {
        val dir = Files.createTempDirectory("perfbench-diff").toFile()
        val broken = Files.createTempFile("perfbench", ".json").toFile().apply { writeText("nope") }
        val args = diffArgs(dir, tempResult(result(10.0)), broken)

        runDiff(args)

        assertFalse(args.outFile!!.exists())
        assertTrue(args.refusalFile!!.readText().startsWith("Refusing to compare: "))
    }

    private fun diffArgs(dir: File, a: File, b: File) = DiffArgs(
        baseline = a,
        current = b,
        json = true,
        outFile = File(dir, "report.json"),
        refusalFile = File(dir, "why.txt"),
    )

    private fun result(uiP50: Double): PerfResult = PerfResult(
        generated = "2026-11-11T12:00:00+00:00",
        config = PerfConfig(scenarios = listOf("ui.home_scroll")),
        machine = DeviceFingerprint("Google", "Pixel 8", "AP1A", "arm64-v8a", "none", "0.1.0"),
        axes = mapOf(
            "ui" to UiAxis(
                config = UiAxisConfig(iterations = 5),
                results = listOf(UiResult("ui.home_scroll", 100, uiP50, uiP50, uiP50, null, emptyList())),
            ),
        ),
    )

    private fun tempResult(result: PerfResult): File =
        Files.createTempFile("perfbench", ".json").toFile().apply {
            writeText(PerfbenchJson.encodeToString(PerfResult.serializer(), result))
        }
}
