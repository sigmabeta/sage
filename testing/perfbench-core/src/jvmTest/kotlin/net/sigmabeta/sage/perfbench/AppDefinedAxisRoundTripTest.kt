package net.sigmabeta.sage.perfbench

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An app-defined axis, with nested objects and fields SAGE has never heard of, written to a file and
 * read back the way a consumer of the result documents reads it.
 */
class AppDefinedAxisRoundTripTest {
    @Test
    fun `a document written to a file and read back still holds every nested and unknown field`() {
        val reread = reread(DOCUMENT)

        assertEquals(DOCUMENT, reread)
        val entry = (reread.axes.getValue("audio") as GenericAxis).entry("a.nsf")
        assertEquals(8.0, entry.getValue("median").toString().toDouble(), 0.0)
        assertEquals(
            """{"pass":2,"cores":["gme","vgm"],"detail":{"underruns":0,"extra":{"k":[1,2]}}}""",
            entry.getValue("telemetry").toString(),
        )
        val body = (reread.axes.getValue("audio") as GenericAxis).body
        assertEquals("future", body.getValue("added_later").toString().trim('"'))
        assertEquals(
            """{"label":"render wall median (s)","field":"median","id_field":"path"}""",
            body.getValue("primary_metric").toString(),
        )
    }

    @Test
    fun `an entry that errored is carried through a write and read back`() {
        val reread = reread(DOCUMENT)

        val errored = (reread.axes.getValue("audio") as GenericAxis).entry("broken.nsf")

        assertEquals("\"timed out\"", errored.getValue("error").toString())
        assertTrue(PerfbenchJson.encodeToString(reread).contains("timed out"))
    }

    private fun reread(result: PerfResult): PerfResult =
        PerfbenchJson.decodeFromString(PerfbenchJson.encodeToString(result))

    private fun GenericAxis.entry(path: String): JsonObject =
        body.getValue("results").jsonArray.map { it.jsonObject }
            .single { (it["path"] as? JsonPrimitive)?.content == path }

    private companion object {
        val DOCUMENT: PerfResult = PerfbenchJson.decodeFromString(
            """
            {
                "generated": "2026-11-11T12:00:00+00:00",
                "config": { "scenarios": ["ui.scroll", "a.nsf", "b.nsf", "broken.nsf"] },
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
                            { "path": "a.nsf", "rtf": 30.0, "median": 8.0,
                              "telemetry": { "pass": 2, "cores": ["gme", "vgm"],
                                             "detail": { "underruns": 0, "extra": { "k": [1, 2] } } } },
                            { "path": "b.nsf", "rtf": 30.0, "median": 2.0, "samples": [2.0] },
                            { "path": "broken.nsf", "error": "timed out" }
                        ]
                    }
                },
                "provenance": { "app_commit": "deadbeef", "nested": { "n": 1 } }
            }
            """.trimIndent(),
        )
    }
}
