// Wire and file text reads closer to the real bytes with its escapes visible.
@file:Suppress("StringShouldBeRawString")

package net.sigmabeta.sage.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ConfigKeysTest {
    private fun keys(toml: String) = ConfigKeys(TomlConfig.parse(FILE, toml), FILE)

    @Test
    fun `reads typed top-level and nested values`() {
        val keys = keys(
            """
            socket = "/run/app.sock"
            port = 8080
            ratio = 1.5
            whole = 3
            tags = ["a", "b"]

            [schedule]
            enabled = true
            at = "02:00"
            """.trimIndent(),
        )

        assertEquals("/run/app.sock", keys.string("socket"))
        assertEquals(8080L, keys.long("port"))
        assertEquals(1.5, keys.double("ratio"))
        assertEquals(3.0, keys.double("whole"))
        assertEquals(listOf("a", "b"), keys.strings("tags"))
        assertEquals(true, keys.boolean("schedule.enabled"))
        assertEquals("02:00", keys.string("schedule.at"))
        assertNull(keys.string("missing"))
        keys.rejectUnknown()
    }

    @Test
    fun `records every read key in order`() {
        val keys = keys("a = 1")
        keys.long("a")
        keys.string("b")
        keys.long("a")

        assertEquals(setOf("a", "b"), keys.readKeys)
        assertEquals(listOf("a", "b"), keys.readKeys.toList())
    }

    @Test
    fun `refuses keys nothing read, sorted and named with the file`() {
        val keys = keys(
            """
            socket = "s"
            zeta = 1
            alpha = 2
            """.trimIndent(),
        )
        keys.string("socket")

        val error = assertFailsWith<ConfigException> { keys.rejectUnknown() }
        assertEquals("config $FILE: unknown setting \"alpha\"; unknown setting \"zeta\"", error.message)
    }

    @Test
    fun `refuses unknown nested keys with their dotted path`() {
        val keys = keys(
            """
            [outer]
            known = 1
            typo = 2

            [outer.inner]
            deep = 3
            """.trimIndent(),
        )
        keys.long("outer.known")

        val error = assertFailsWith<ConfigException> { keys.rejectUnknown() }
        assertEquals(
            "config $FILE: unknown setting \"outer.inner\"; unknown setting \"outer.inner.deep\"; " +
                "unknown setting \"outer.typo\"",
            error.message,
        )
    }

    @Test
    fun `a table read through a nested key is not itself unknown`() {
        val keys = keys(
            """
            [a.b]
            c = 1
            """.trimIndent(),
        )
        keys.long("a.b.c")

        keys.rejectUnknown()
    }

    @Test
    fun `a top-level key under a table header gets a hint`() {
        val keys = keys(
            """
            [schedule]
            at = "02:00"
            socket = "/s"
            """.trimIndent(),
        )
        keys.string("schedule.at")
        keys.string("socket")

        val error = assertFailsWith<ConfigException> { keys.rejectUnknown() }
        assertEquals("config $FILE: \"schedule.socket\" is a top-level setting, not a key of [schedule]", error.message)
    }

    @Test
    fun `a value of the wrong type names the file and the key`() {
        val keys = keys("port = \"eighty\"")

        val error = assertFailsWith<ConfigException> { keys.long("port") }
        assertEquals(true, error.message.orEmpty().startsWith("config $FILE: setting \"port\": "))
    }

    @Test
    fun `a list with a non-string member is refused`() {
        val keys = keys("tags = [1, 2]")

        val error = assertFailsWith<ConfigException> { keys.strings("tags") }
        assertEquals("config $FILE: setting \"tags\" must be a list of strings", error.message)
    }

    @Test
    fun `a string where a list belongs is refused`() {
        val keys = keys("tags = \"a\"")

        val error = assertFailsWith<ConfigException> { keys.strings("tags") }
        assertEquals(true, error.message.orEmpty().startsWith("config $FILE: setting \"tags\": "))
    }

    private companion object {
        const val FILE = "/home/u/.config/my-app/config.toml"
    }
}
