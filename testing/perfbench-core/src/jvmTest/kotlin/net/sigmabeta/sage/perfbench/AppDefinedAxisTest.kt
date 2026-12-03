package net.sigmabeta.sage.perfbench

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** An axis SAGE has never heard of, and provenance it cannot interpret, must survive untouched. */
class AppDefinedAxisTest {
    @Test
    fun `an unknown axis class and its fields round-trip losslessly`() {
        val back = PerfbenchJson.decodeFromString<PerfResult>(PerfbenchJson.encodeToString(decode(DOCUMENT)))

        assertEquals(decode(DOCUMENT), back)
        val audio = assertIs<GenericAxis>(back.axes.getValue("audio"))
        assertEquals("audio", audio.type)
        assertTrue(PerfbenchJson.encodeToString(back).contains("\"cpu_s\": 0.9"))
    }

    @Test
    fun `an unknown axis serialises with its class key first`() {
        val axis = PerfbenchJson.parseToJsonElement(PerfbenchJson.encodeToString(decode(DOCUMENT)))
            .jsonObject.getValue("axes").jsonObject.getValue("audio").jsonObject

        assertEquals("class", axis.keys.first())
    }

    @Test
    fun `app-specific provenance round-trips as written`() {
        val result = decode(DOCUMENT)

        assertEquals("deadbeef", result.provenance!!.getValue("app_commit").toString().trim('"'))
        val reEncoded = PerfbenchJson.parseToJsonElement(PerfbenchJson.encodeToString(result)).jsonObject
        assertEquals(result.provenance, reEncoded["provenance"])
    }

    @Test
    fun `a declared primary metric is carried in the axis body untouched`() {
        val audio = decode(DOCUMENT).axes.getValue("audio") as GenericAxis

        assertEquals(
            """{"label":"render wall median (s)","field":"median","id_field":"path"}""",
            audio.body.getValue("primary_metric").toString(),
        )
    }

    @Test
    fun `an axis object without a class key is rejected`() {
        val broken = DOCUMENT.replace("\"class\": \"audio\",", "")

        val failure = runCatching { decode(broken) }.exceptionOrNull()

        assertTrue(failure is SerializationException)
    }

    @Test
    fun `provenance and fixture hash are left out of the file when unset`() {
        val json = PerfbenchJson.encodeToString(decode(DOCUMENT).copy(provenance = null, fixtureHash = null))

        assertTrue(!json.contains("provenance"))
        assertTrue(!json.contains("fixture_hash"))
    }

    @Test
    fun `a fixture hash round-trips as written`() {
        val result = decode(DOCUMENT).copy(fixtureHash = "1a2b3c")

        val back = PerfbenchJson.decodeFromString<PerfResult>(PerfbenchJson.encodeToString(result))

        assertEquals("1a2b3c", back.fixtureHash)
        assertTrue(PerfbenchJson.encodeToString(result).contains("\"fixture_hash\": \"1a2b3c\""))
    }

    private fun decode(json: String): PerfResult = PerfbenchJson.decodeFromString(json)

    private companion object {
        val DOCUMENT = """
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
                        "primary_metric": { "label": "render wall median (s)", "field": "median", "id_field": "path" },
                        "results": [
                            { "path": "a.nsf", "rtf": 30.0, "cpu_s": 0.9, "median": 1.0, "samples": [1.0, 1.0] },
                            { "path": "b.nsf", "rtf": 30.0, "median": 2.0, "samples": [2.0] },
                            { "path": "broken.nsf", "error": "unsupported" }
                        ]
                    }
                },
                "provenance": { "app_commit": "deadbeef", "flags": ["x", "y"], "nested": { "n": 1 } }
            }
        """.trimIndent()
    }
}
