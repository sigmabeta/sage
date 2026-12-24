package net.sigmabeta.sage.config

import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.ServerSocketChannel
import java.nio.file.Files
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigHelpersTest {
    @Test
    fun `expandPath expands only a leading tilde token`() {
        assertEquals("/home/u", expandPath("~", "/home/u"))
        assertEquals("/home/u/a/b", expandPath("~/a/b", "/home/u"))
        assertEquals("~other/a", expandPath("~other/a", "/home/u"))
        assertEquals("/abs/~/x", expandPath("/abs/~/x", "/home/u"))
        assertEquals("", expandPath("", "/home/u"))
    }

    @Test
    fun `expandPathList expands every entry`() {
        assertEquals("/home/u/bin:/usr/bin:/home/u", expandPathList("~/bin:/usr/bin:~", "/home/u", ":"))
        assertEquals("", expandPathList("", "/home/u", ":"))
    }

    @Test
    fun `parseDuration reads Go-style durations`() {
        val cases = mapOf(
            "30s" to Duration.ofSeconds(30),
            "1m30s" to Duration.ofSeconds(90),
            "500ms" to Duration.ofMillis(500),
            "1.5h" to Duration.ofMinutes(90),
            "2us" to Duration.ofNanos(2_000),
            "2µs" to Duration.ofNanos(2_000),
            "7ns" to Duration.ofNanos(7),
            "-5s" to Duration.ofSeconds(-5),
            "+5s" to Duration.ofSeconds(5),
            " 10m " to Duration.ofMinutes(10),
        )
        cases.forEach { (text, expected) -> assertEquals(expected, parseDuration(text), text) }
    }

    @Test
    fun `parseDuration refuses anything without a unit`() {
        listOf("", "0", "30", "s", "-", "1x", "1s2", "1 s", "abc").forEach { assertNull(parseDuration(it), it) }
    }

    @Test
    fun `parseClock reads HH colon MM`() {
        assertEquals(Duration.ZERO, parseClock("00:00"))
        assertEquals(Duration.ofMinutes(2 * 60L), parseClock("02:00"))
        assertEquals(Duration.ofMinutes(23 * 60L + 59), parseClock(" 23:59 "))
        listOf("24:00", "12:60", "2:00", "02:0", "0200", "").forEach { assertNull(parseClock(it), it) }
    }

    @Test
    fun `checkSocketPath allows the limit and refuses one byte more`() {
        checkSocketPath("/" + "a".repeat(SOCKET_PATH_LIMIT - 1))

        val long = "/" + "a".repeat(SOCKET_PATH_LIMIT)
        val error = assertFailsWith<ConfigException> { checkSocketPath(long) }
        assertEquals("socket path $long is 103 bytes, over the 102-byte limit", error.message)
    }

    @Test
    fun `the socket path limit is the longest path Java can bind`() {
        assertEquals(102, SOCKET_PATH_LIMIT)
        val dir = Files.createTempDirectory("sock")
        try {
            val room = SOCKET_PATH_LIMIT - dir.toString().toByteArray(Charsets.UTF_8).size - 1
            assertTrue(room > 0, "temporary directory too long: $dir")
            val path = dir.resolve("a".repeat(room))
            assertEquals(SOCKET_PATH_LIMIT, path.toString().toByteArray(Charsets.UTF_8).size)
            checkSocketPath(path.toString())

            ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { server ->
                server.bind(UnixDomainSocketAddress.of(path))
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `runtimeSocketPath prefers a non-empty XDG_RUNTIME_DIR`() {
        val runtime = mapOf("XDG_RUNTIME_DIR" to "/run/user/1")
        val empty = mapOf("XDG_RUNTIME_DIR" to "")

        assertEquals("/run/user/1/app.sock", runtimeSocketPath("app.sock", "/state", runtime::get))
        assertEquals("/state/app.sock", runtimeSocketPath("app.sock", "/state", empty::get))
        assertEquals("/state/app.sock", runtimeSocketPath("app.sock", "/state") { null })
    }

    @Test
    fun `ConfigEnv uses the first set name`() {
        val env = ConfigEnv(mapOf("NEW" to "", "OLD" to "old", "ONLY" to "x")::get)

        assertEquals("", env.raw("NEW", "OLD"))
        assertNull(env.string("NEW", "OLD"))
        assertEquals("old", env.string("OLD", "NEW"))
        assertEquals("x", env.string("MISSING", "ONLY"))
        assertNull(env.raw("MISSING"))
    }

    @Test
    fun `ConfigEnv reads booleans and numbers`() {
        val env = ConfigEnv(mapOf("T" to "True", "F" to "0", "BAD" to "yes", "N" to "42", "NAN" to "x")::get)

        assertEquals(true, env.boolean("T"))
        assertEquals(false, env.boolean("F"))
        assertNull(env.boolean("BAD"))
        assertNull(env.boolean("MISSING"))
        assertEquals(42L, env.long("N"))
        assertNull(env.long("NAN"))
    }

    @Test
    fun `parseBoolean accepts exactly the listed spellings`() {
        listOf("1", "t", "T", "true", "TRUE", "True").forEach { assertEquals(true, ConfigEnv.parseBoolean(it), it) }
        listOf("0", "f", "F", "false", "FALSE", "False").forEach { assertEquals(false, ConfigEnv.parseBoolean(it), it) }
        listOf("", "yes", "on", "tRUE", " true").forEach { assertNull(ConfigEnv.parseBoolean(it), it) }
    }
}
