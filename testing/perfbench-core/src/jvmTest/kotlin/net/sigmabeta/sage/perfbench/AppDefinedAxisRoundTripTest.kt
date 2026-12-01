package net.sigmabeta.sage.perfbench

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An app-defined axis, with nested objects and fields SAGE has never heard of, carried through the
 * whole path an app uses it on: recorded, merged into a baseline, written, read back and compared.
 */
class AppDefinedAxisRoundTripTest {
    @Test
    fun `a baseline written to a file and read back still holds every nested and unknown field`() {
        val recordings = listOf(9.0, 7.0, 8.0).mapIndexed { index, wall -> document(wall, pass = index) }

        val baseline = merged(recordings)
        val reread = PerfbenchJson.decodeFromString<PerfResult>(PerfbenchJson.encodeToString(baseline))

        assertEquals(baseline, reread)
        val entry = (reread.axes.getValue("audio") as GenericAxis).entriesById().getValue("a.nsf")
        assertEquals(8.0, entry.getValue("median").toString().toDouble(), 0.0)
        // The whole median entry, nested array and object included: nothing from another pass.
        assertEquals(
            """{"pass":2,"cores":["gme","vgm"],"detail":{"underruns":0,"extra":{"k":[1,2]}}}""",
            entry.getValue("telemetry").toString(),
        )
        val body = (reread.axes.getValue("audio") as GenericAxis).body
        assertEquals("future", body.getValue("added_later").toString().trim('"'))
    }

    @Test
    fun `a current run is compared against the baseline read back from its file`() {
        val baseline = reread(merged(listOf(document(2.0, pass = 0))))

        val faster = assertCompared(compareRuns(baseline, document(1.0, pass = 1)))
        val audio = faster.axes.single { it.axis == "audio" }

        assertEquals(2.0, audio.scenarios.single { it.scenario == "a.nsf" }.ratio, 1e-9)
        assertEquals(1.0, audio.scenarios.single { it.scenario == "b.nsf" }.ratio, 1e-9)
        assertEquals("render wall median (s)", audio.metricLabel)
    }

    @Test
    fun `the threshold decides whether an app-defined axis regressed`() {
        val baseline = document(1.0, pass = 0)
        val slower = document(1.25, pass = 1) // a.nsf ratio 0.8, b.nsf 1.0: geometric mean ~0.894

        val strict = assertCompared(compareRuns(baseline, slower, threshold = 0.95))
        val lenient = assertCompared(compareRuns(baseline, slower, threshold = 0.5))
        val defaulted = assertCompared(compareRuns(baseline, slower))

        assertTrue(strict.regressed)
        assertFalse(lenient.regressed)
        assertEquals(strict.regressed, defaulted.regressed)
        assertEquals(0.95, strict.threshold, 0.0)
        assertEquals(0.5, lenient.threshold, 0.0)
    }

    @Test
    fun `an axis kept from the baseline only is not compared and a different file set is refused`() {
        val baseline = document(1.0, pass = 0)
        val withoutAudio = baseline.copy(axes = baseline.axes - "audio", config = PerfConfig(listOf("ui.scroll")))

        val outcome = compareRuns(baseline, withoutAudio)

        assertTrue(outcome is DiffOutcome.Refused)
        assertTrue((outcome as DiffOutcome.Refused).reason is DiffRefusal.ScenarioSetMismatch)
    }

    @Test
    fun `an entry that errored in the current run is carried and does not stop the others being compared`() {
        val baseline = document(1.0, pass = 0)
        val current = document(1.0, pass = 1).replacingEntry("a.nsf", """{"path":"a.nsf","error":"timed out"}""")

        val report = assertCompared(compareRuns(baseline, current))

        assertEquals(listOf("b.nsf"), report.axes.single { it.axis == "audio" }.scenarios.map { it.scenario })
        assertTrue(PerfbenchJson.encodeToString(current).contains("timed out"))
    }

    private fun assertCompared(outcome: DiffOutcome): DiffReport = assertIs<DiffOutcome.Compared>(outcome).report

    private fun merged(recordings: List<PerfResult>): PerfResult =
        assertIs<BaselineOutcome.Merged>(medianBaseline(recordings)).result

    private fun reread(result: PerfResult): PerfResult =
        PerfbenchJson.decodeFromString(PerfbenchJson.encodeToString(result))

    private fun PerfResult.replacingEntry(id: String, replacement: String): PerfResult {
        val audio = axes.getValue("audio") as GenericAxis
        val replaced = audio.body.getValue("results").jsonArray.map { entry ->
            if (entry.jsonObject["path"].toString().trim('"') == id) {
                PerfbenchJson.parseToJsonElement(replacement)
            } else {
                entry
            }
        }
        val body = JsonObject(audio.body + ("results" to kotlinx.serialization.json.JsonArray(replaced)))
        return copy(axes = axes + ("audio" to GenericAxis(audio.type, body)))
    }

    private fun document(aMedian: Double, pass: Int): PerfResult = PerfbenchJson.decodeFromString(
        """
        {
            "generated": "2026-11-11T12:00:00+00:00",
            "config": { "scenarios": ["ui.scroll", "a.nsf", "b.nsf"] },
            "machine": {
                "manufacturer": "Google", "model": "Pixel 8", "android_build": "AP1A",
                "abi": "arm64-v8a", "thermal_status": "none", "app_version": "1.0"
            },
            "axes": {
                "ui": {
                    "class": "ui",
                    "config": { "iterations": 5 },
                    "results": [
                        { "scenario": "ui.scroll", "frames": 10, "frame_p50_ms": 8.0,
                          "frame_p90_ms": 9.0, "frame_p99_ms": 10.0 }
                    ]
                },
                "audio": {
                    "class": "audio",
                    "config": { "sample_seconds": 30, "repeats": 3 },
                    "added_later": "future",
                    "primary_metric": { "label": "render wall median (s)", "field": "median", "id_field": "path" },
                    "results": [
                        { "path": "a.nsf", "rtf": 30.0, "median": $aMedian,
                          "telemetry": { "pass": $pass, "cores": ["gme", "vgm"],
                                         "detail": { "underruns": 0, "extra": { "k": [1, 2] } } } },
                        { "path": "b.nsf", "rtf": 30.0, "median": 2.0, "samples": [2.0] }
                    ]
                }
            },
            "provenance": { "app_commit": "deadbeef", "nested": { "n": 1 } }
        }
        """.trimIndent(),
    )
}
