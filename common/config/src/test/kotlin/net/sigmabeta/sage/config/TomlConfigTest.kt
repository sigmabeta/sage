// Wire and file text reads closer to the real bytes with its escapes visible.
@file:Suppress("StringShouldBeRawString")

package net.sigmabeta.sage.config

import net.sigmabeta.sage.appdirs.AppDirHost
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TomlConfigTest {
    private fun host(env: Map<String, String> = emptyMap(), os: String = "Mac OS X") = AppDirHost(
        osName = os,
        userHome = "/home/u",
        env = env::get,
        property = { null },
    )

    @Test
    fun `the default path is under the home config directory on every OS`() {
        assertEquals("/home/u/.config/my-app/config.toml", TomlConfig.defaultConfigPath("my-app", host = host()))
        assertEquals(
            "/home/u/.config/my-app/config.toml",
            TomlConfig.defaultConfigPath("my-app", host = host(os = "Linux")),
        )
    }

    @Test
    fun `the default path follows an absolute XDG_CONFIG_HOME and takes a file name`() {
        val host = host(env = mapOf("XDG_CONFIG_HOME" to "/xdg"))

        assertEquals("/xdg/my-app/settings.toml", TomlConfig.defaultConfigPath("my-app", "settings.toml", host))
    }

    @Test
    fun `a relative XDG_CONFIG_HOME is ignored`() {
        val host = host(env = mapOf("XDG_CONFIG_HOME" to "relative"))

        assertEquals("/home/u/.config/my-app/config.toml", TomlConfig.defaultConfigPath("my-app", host = host))
    }

    @Test
    fun `a missing file reads as null`() {
        val dir = Files.createTempDirectory("config-test")
        val path = dir.resolve("absent.toml").toString()

        assertNull(TomlConfig.readFile(path))
        assertNull(TomlConfig.keys(path))
    }

    @Test
    fun `an existing file is read and parsed`() {
        val file = Files.createTempDirectory("config-test").resolve("config.toml")
        Files.writeString(file, "name = \"x\"\n")

        val keys = assertNotNull(TomlConfig.keys(file.toString()))
        assertEquals("x", keys.string("name"))
        assertEquals(file.toString(), keys.filePath)
    }

    @Test
    fun `a file that cannot be read names it`() {
        val dir = Files.createTempDirectory("config-test")

        val error = assertFailsWith<ConfigException> { TomlConfig.readFile(dir.toString()) }
        assertTrue(error.message.orEmpty().startsWith("read config $dir: "))
    }

    @Test
    fun `a syntax error names the file`() {
        val error = assertFailsWith<ConfigException> { TomlConfig.parse("/c.toml", "name = ") }

        assertTrue(error.message.orEmpty().startsWith("parse config /c.toml: "))
    }
}
