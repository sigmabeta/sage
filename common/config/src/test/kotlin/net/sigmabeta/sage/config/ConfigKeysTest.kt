// Wire and file text reads closer to the real bytes with its escapes visible.
@file:Suppress("StringShouldBeRawString")

package net.sigmabeta.sage.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

    @Test
    fun `tables reads each entry in file order`() {
        val keys = keys(
            """
            [[jobs]]
            name = "alpha"
            port = 1

            [[jobs]]
            name = "beta"
            port = 2
            """.trimIndent(),
        )

        val jobs = assertNotNull(keys.tables("jobs"))
        assertEquals(listOf("alpha", "beta"), jobs.map { it.string("name") })
        assertEquals(listOf(1L, 2L), jobs.map { it.long("port") })
        keys.rejectUnknown()
    }

    @Test
    fun `tables is null when absent`() {
        val keys = keys("other = 1")

        assertNull(keys.tables("jobs"))
        keys.long("other")
        keys.rejectUnknown()
    }

    @Test
    fun `an empty array of tables reads as an empty list`() {
        val keys = keys("jobs = []")

        assertEquals(emptyList<ConfigKeys>(), keys.tables("jobs"))
        keys.rejectUnknown()
    }

    @Test
    fun `an unknown key in the second entry names the section and entry`() {
        val keys = keys(
            """
            [[jobs]]
            name = "alpha"

            [[jobs]]
            name = "beta"
            retry = 3
            """.trimIndent(),
        )
        val jobs = assertNotNull(keys.tables("jobs"))
        jobs.forEach { it.string("name") }

        val error = assertFailsWith<ConfigException> { keys.rejectUnknown() }
        assertEquals("config $FILE: [jobs] entry 2: unknown setting \"retry\"", error.message)
    }

    @Test
    fun `a wrong-typed value inside an entry names the file and key`() {
        val keys = keys(
            """
            [[jobs]]
            port = "eighty"
            """.trimIndent(),
        )
        val entry = assertNotNull(keys.tables("jobs")).single()

        val error = assertFailsWith<ConfigException> { entry.long("port") }
        assertTrue(error.message.orEmpty().startsWith("config $FILE: setting \"port\": "))
    }

    @Test
    fun `a section that is not an array of tables is refused`() {
        val table = keys("[jobs]\nname = \"alpha\"")
        val string = keys("jobs = \"alpha\"")

        val tableError = assertFailsWith<ConfigException> { table.tables("jobs") }
        val stringError = assertFailsWith<ConfigException> { string.tables("jobs") }
        assertTrue(tableError.message.orEmpty().startsWith("config $FILE: setting \"jobs\": "))
        assertTrue(stringError.message.orEmpty().startsWith("config $FILE: setting \"jobs\": "))
    }

    @Test
    fun `an array mixing tables with other values is refused`() {
        val keys = keys("jobs = [{ name = \"alpha\" }, \"beta\"]")

        val error = assertFailsWith<ConfigException> { keys.tables("jobs") }
        assertEquals("config $FILE: setting \"jobs\": entry 2 is not a table", error.message)
    }

    @Test
    fun `nested array of tables reads through its dotted key`() {
        val keys = keys(
            """
            [a]
            x = 1

            [[a.b]]
            name = "one"

            [[a.b]]
            name = "two"
            """.trimIndent(),
        )

        assertEquals(1L, keys.long("a.x"))
        val entries = assertNotNull(keys.tables("a.b"))
        assertEquals(listOf("one", "two"), entries.map { it.string("name") })
        keys.rejectUnknown()
    }

    @Test
    fun `an array of tables nobody asked for is still refused`() {
        val keys = keys("[[jobs]]\nname = \"alpha\"")

        val error = assertFailsWith<ConfigException> { keys.rejectUnknown() }
        assertEquals("config $FILE: unknown setting \"jobs\"", error.message)
    }

    private companion object {
        const val FILE = "/home/u/.config/my-app/config.toml"
    }
}
