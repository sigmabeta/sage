package net.sigmabeta.sage.server.metrics

import net.sigmabeta.sage.server.EnvReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetricsConfigTest {
    private fun config(vararg pairs: Pair<String, String>) = MetricsConfig.fromEnv(EnvReader.of(mapOf(*pairs)))

    @Test
    fun `unset variables give the shared defaults`() {
        val config = config()
        assertEquals(9464, config.port)
        assertEquals("127.0.0.1", config.bindHost)
        assertTrue(config.enabled)
    }

    @Test
    fun `the port is read from its variable`() {
        assertEquals(9999, config("SAGE_METRICS_PORT" to "9999").port)
    }

    @Test
    fun `an unusable port falls back to the default`() {
        for (raw in listOf("", " ", "abc", "9464 ", "1.5", "99999999999")) {
            assertEquals(9464, config("SAGE_METRICS_PORT" to raw).port, "SAGE_METRICS_PORT=\"$raw\"")
        }
    }

    @Test
    fun `port off disables the listener, in any case and with surrounding space`() {
        for (raw in listOf("off", "OFF", "Off", " off ")) {
            val config = config("SAGE_METRICS_PORT" to raw)
            assertNull(config.port, "SAGE_METRICS_PORT=\"$raw\"")
            assertFalse(config.enabled, "SAGE_METRICS_PORT=\"$raw\"")
        }
    }

    @Test
    fun `port zero is a usable port`() {
        val config = config("SAGE_METRICS_PORT" to "0")
        assertEquals(0, config.port)
        assertTrue(config.enabled)
    }

    @Test
    fun `the bind host is read from its variable`() {
        assertEquals("0.0.0.0", config("SAGE_METRICS_BIND_HOST" to "0.0.0.0").bindHost)
    }

    @Test
    fun `a blank bind host falls back to the default`() {
        assertEquals("127.0.0.1", config("SAGE_METRICS_BIND_HOST" to "  ").bindHost)
    }

    @Test
    fun `a config can be written by hand with the shared defaults`() {
        val config = MetricsConfig(port = null)
        assertNull(config.port)
        assertEquals("127.0.0.1", config.bindHost)
        assertFalse(config.enabled)
    }
}
