package net.sigmabeta.sage.telemetry

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Parsing of the asset text. The texts are what `sage.android.app` writes, as pinned in the build logic's
 * `TelemetryConfigRenderingTest`, or broken variants of it.
 */
class AndroidTelemetryEndpointTest {
    private fun read(asset: String?) = telemetryEndpoint(asset).let { it.url to it.token }

    @Test
    fun `the values are the asset's`() {
        assertEquals("telemetry.properties", TELEMETRY_ASSET)
        assertEquals("https://c.example.com/v1/logs" to "abc", read("url=https://c.example.com/v1/logs\ntoken=abc\n"))
    }

    @Test
    fun `escaped characters are read back`() {
        val written = """a"b\\c${'$'}d${'$'}{e}=:#!\u2028\u000a</script>\u00e9"""
        val awkward = """a"b\c${'$'}d${'$'}{e}=:#!""" + "\u2028\n</script>é"

        assertEquals(awkward to awkward, read("url=$written\ntoken=$written\n"))
    }

    @Test
    fun `a build that was given nothing has a blank endpoint`() {
        listOf(null, "", "url=\ntoken=\n", "not a properties file").forEach { asset ->
            assertEquals(true, telemetryEndpoint(asset).isBlank, "$asset")
        }
    }

    @Test
    fun `an asset with a broken escape is unreadable, not a crash`() {
        assertEquals("" to "", read("url=https://c.example.com/v1/logs\n" + """token=\u12"""))
    }
}
