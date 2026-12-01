package net.sigmabeta.sage.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EnvReaderTest {
    private fun env(vararg pairs: Pair<String, String>) = EnvReader.of(mapOf(*pairs))

    @Test
    fun `an unset variable gives the default port`() {
        assertEquals(8080, env().port("PORT", default = 8080))
    }

    @Test
    fun `a numeric port is read as given`() {
        assertEquals(9000, env("PORT" to "9000").port("PORT", default = 8080))
    }

    @Test
    fun `a port that is not a number falls back to the default`() {
        for (raw in listOf("", " ", "abc", "80x", "9000 ", " 9000", "1.5", "99999999999")) {
            assertEquals(8080, env("PORT" to raw).port("PORT", default = 8080), "PORT=\"$raw\"")
        }
    }

    @Test
    fun `a port is not range-checked`() {
        // The shipped servers hand any integer on to the engine, which fails at bind time. Kept.
        assertEquals(70000, env("PORT" to "70000").port("PORT", default = 8080))
        assertEquals(-1, env("PORT" to "-1").port("PORT", default = 8080))
    }

    @Test
    fun `text is the raw value when it is not blank`() {
        assertEquals("127.0.0.1", env("HOST" to "127.0.0.1").text("HOST"))
        assertEquals(" padded ", env("HOST" to " padded ").text("HOST"), "the value is not trimmed")
    }

    @Test
    fun `text is absent when the variable is unset or blank`() {
        assertNull(env().text("HOST"))
        assertNull(env("HOST" to "").text("HOST"))
        assertNull(env("HOST" to "  \t").text("HOST"))
    }

    @Test
    fun `text falls back to the default when absent`() {
        assertEquals("0.0.0.0", env("HOST" to " ").text("HOST", default = "0.0.0.0"))
        assertEquals("::1", env("HOST" to "::1").text("HOST", default = "0.0.0.0"))
    }

    @Test
    fun `a flag accepts the usual truthy spellings and nothing else`() {
        val cases = mapOf(
            "true" to true,
            "TRUE" to true,
            "1" to true,
            "yes" to true,
            "on" to true,
            " true " to true,
            "false" to false,
            "0" to false,
            "no" to false,
            "off" to false,
            "" to false,
            "enabled" to false,
            "2" to false,
        )
        for ((raw, expected) in cases) {
            assertEquals(expected, env("FLAG" to raw).flag("FLAG"), "FLAG=\"$raw\"")
        }
    }

    @Test
    fun `an unset flag is off`() {
        assertEquals(false, env().flag("FLAG"))
    }

    @Test
    fun `a list is split on commas, trimmed and stripped of blanks`() {
        assertEquals(
            listOf("https://a.example", "https://b.example"),
            env("ORIGINS" to " https://a.example , ,https://b.example,").list("ORIGINS"),
        )
    }

    @Test
    fun `an unset or blank list is empty`() {
        assertEquals(emptyList(), env().list("ORIGINS"))
        assertEquals(emptyList(), env("ORIGINS" to " , ").list("ORIGINS"))
    }

    @Test
    fun `the system reader looks at the process environment`() {
        // PATH is set on every machine the tests run on.
        assertEquals(System.getenv("PATH"), EnvReader.system().text("PATH"))
    }
}
