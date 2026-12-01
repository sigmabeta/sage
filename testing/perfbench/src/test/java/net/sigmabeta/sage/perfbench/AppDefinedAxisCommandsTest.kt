package net.sigmabeta.sage.perfbench

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two commands, run on files, over an axis the CLI has no schema for. */
class AppDefinedAxisCommandsTest {
    private val dir: File = Files.createTempDirectory("perfbench-app-axis").toFile().apply { deleteOnExit() }

    @Test
    fun `recordings merge into a baseline file that diff then reads, keeping the app's own fields`() {
        val baseline = File(dir, "baseline.json")
        runBaseline(
            BaselineArgs(
                recordings = listOf(recording("r1", 9.0), recording("r2", 7.0), recording("r3", 8.0)),
                outFile = baseline,
                summaryFile = File(dir, "summary.txt"),
            ),
        )
        val report = File(dir, "report.json")

        runDiff(diffArgs(baseline, recording("now", 8.0), report = report))

        // The median recording (8.0 is r3) supplied the whole entry, nested fields included.
        assertTrue(baseline.readText().contains("\"scratch\": \"r3\""))
        assertTrue(baseline.readText().contains("\"deep\""))
        val json = report.readText()
        assertTrue(json, json.contains("\"axis\": \"audio\""))
        assertTrue(json, json.contains("\"regressed\": false"))
    }

    @Test
    fun `diff gates an app-defined axis by the threshold it is given`() {
        val baseline = recording("base", 1.0)
        val slower = recording("slow", 1.25)
        val strict = File(dir, "strict.json")
        val lenient = File(dir, "lenient.json")

        runDiff(diffArgs(baseline, slower, report = strict, threshold = 0.95))
        runDiff(diffArgs(baseline, slower, report = lenient, threshold = 0.5))

        assertTrue(strict.readText().contains("\"regressed\": true"))
        assertTrue(lenient.readText().contains("\"regressed\": false"))
    }

    @Test
    fun `a missing baseline is a refusal with a reason and no report, never an exception`() {
        val report = File(dir, "none.json")
        val why = File(dir, "why.txt")

        runDiff(diffArgs(File(dir, "never-recorded.json"), recording("now", 1.0), report = report, refusal = why))

        assertFalse(report.exists())
        assertTrue(why.readText().startsWith("Refusing to compare: "))
        assertTrue(why.readText().contains("re-record the baseline"))
    }

    private fun diffArgs(
        baseline: File,
        current: File,
        report: File,
        refusal: File = File(dir, "refusal-${report.name}.txt"),
        threshold: Double = DEFAULT_REGRESSION_THRESHOLD,
    ) = DiffArgs(baseline, current, json = true, threshold = threshold, outFile = report, refusalFile = refusal)

    /** A recording of one ui scenario and an audio axis the CLI knows only through its declared metric. */
    private fun recording(name: String, wall: Double): File = File(dir, "$name.json").apply {
        writeText(
            """
            {
                "generated": "2026-11-11T12:00:00+00:00",
                "config": { "scenarios": ["ui.scroll", "a.nsf"] },
                "machine": { "manufacturer": "Google", "model": "Pixel 8", "android_build": "AP1A",
                             "abi": "arm64-v8a", "thermal_status": "none", "app_version": "1.0" },
                "axes": {
                    "ui": { "class": "ui", "config": { "iterations": 5 },
                            "results": [ { "scenario": "ui.scroll", "frames": 10, "frame_p50_ms": 8.0,
                                           "frame_p90_ms": 9.0, "frame_p99_ms": 10.0 } ] },
                    "audio": { "class": "audio", "config": { "repeats": 3 },
                               "primary_metric": { "label": "render wall median (s)", "field": "median", "id_field": "path" },
                               "results": [ { "path": "a.nsf", "median": $wall, "scratch": "$name",
                                              "deep": { "list": [ { "x": 1 } ] } } ] }
                }
            }
            """.trimIndent(),
        )
    }
}
