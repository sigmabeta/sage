package net.sigmabeta.sage.appdirs

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every input comes through [AppDirHost], so no case reads the machine running the test. Expected
 * paths are literals; they are compared as [File]s built from the same segments, which keeps the
 * comparison independent of the host's separator.
 */
class AppDirsTest {
    private val home = "/home/user"

    private fun host(
        os: String,
        env: Map<String, String> = emptyMap(),
        props: Map<String, String> = emptyMap(),
    ) = AppDirHost(osName = os, userHome = home, env = env::get, property = props::get)

    private fun data(
        host: AppDirHost,
        layout: AppDirLayout = AppDirLayout.PerOs,
        overrideProperty: String? = null,
    ) = appDataDir("app", "App", layout, overrideProperty, host)

    private fun config(
        host: AppDirHost,
        layout: AppDirLayout = AppDirLayout.PerOs,
        overrideProperty: String? = null,
    ) = appConfigDir("app", "App", layout, overrideProperty, host)

    private class Case(val name: String, val env: Map<String, String>, val expected: String)

    private fun check(os: String, variable: String, cases: List<Case>, resolve: (AppDirHost) -> File) {
        cases.forEach { case ->
            assertEquals(File(case.expected), resolve(host(os, case.env)), "$os $variable ${case.name}")
        }
    }

    private fun xdgCases(variable: String, fallback: String) = listOf(
        Case("unset", emptyMap(), "$home/$fallback/app"),
        Case("empty", mapOf(variable to ""), "$home/$fallback/app"),
        Case("blank", mapOf(variable to "  "), "$home/$fallback/app"),
        Case("relative", mapOf(variable to "relative/path"), "$home/$fallback/app"),
        Case("absolute", mapOf(variable to "/custom"), "/custom/app"),
    )

    @Test
    fun `linux data follows XDG_DATA_HOME`() {
        check("Linux", "XDG_DATA_HOME", xdgCases("XDG_DATA_HOME", ".local/share")) { data(it) }
    }

    @Test
    fun `linux config follows XDG_CONFIG_HOME`() {
        check("Linux", "XDG_CONFIG_HOME", xdgCases("XDG_CONFIG_HOME", ".config")) { config(it) }
    }

    @Test
    fun `an unknown OS is treated like linux`() {
        assertEquals(File("$home/.local/share/app"), data(host("FreeBSD")))
        assertEquals(File("$home/.config/app"), config(host("FreeBSD")))
    }

    @Test
    fun `the xdg layout gives linux paths on every OS`() {
        listOf("Linux", "Mac OS X", "Windows 11").forEach { os ->
            val env = mapOf("XDG_DATA_HOME" to "/x/data", "XDG_CONFIG_HOME" to "/x/config")
            assertEquals(File("/x/data/app"), data(host(os, env), AppDirLayout.Xdg), os)
            assertEquals(File("/x/config/app"), config(host(os, env), AppDirLayout.Xdg), os)
            assertEquals(File("$home/.local/share/app"), data(host(os), AppDirLayout.Xdg), os)
            assertEquals(File("$home/.config/app"), config(host(os), AppDirLayout.Xdg), os)
        }
    }

    @Test
    fun `the home dot layout gives one directory under home on every OS for data and config`() {
        listOf("Linux", "Mac OS X", "Windows 11").forEach { os ->
            val env = mapOf("XDG_DATA_HOME" to "/x/data", "LOCALAPPDATA" to "C:\\L")
            assertEquals(File("$home/.app"), appDataDir(".app", "App", AppDirLayout.HomeDot, null, host(os, env)))
            assertEquals(File("$home/.app"), appConfigDir(".app", "App", AppDirLayout.HomeDot, null, host(os, env)))
        }
    }

    @Test
    fun `macOS uses Application Support with the native name for data and config`() {
        listOf("Mac OS X", "Darwin").forEach { os ->
            val env = mapOf("XDG_DATA_HOME" to "/x", "XDG_CONFIG_HOME" to "/y")
            assertEquals(File("$home/Library/Application Support/App"), data(host(os, env)), os)
            assertEquals(File("$home/Library/Application Support/App"), config(host(os, env)), os)
        }
    }

    @Test
    fun `windows data prefers LOCALAPPDATA then APPDATA then home AppData Local`() {
        val local = "C:\\Users\\u\\AppData\\Local"
        val roaming = "C:\\Users\\u\\AppData\\Roaming"
        val fallback = File(home, "AppData/Local").path
        check(
            "Windows 11",
            "LOCALAPPDATA",
            listOf(
                Case("both", mapOf("LOCALAPPDATA" to local, "APPDATA" to roaming), "$local${File.separator}App"),
                Case("only roaming", mapOf("APPDATA" to roaming), "$roaming${File.separator}App"),
                Case("empty local", mapOf("LOCALAPPDATA" to "", "APPDATA" to roaming), "$roaming${File.separator}App"),
                Case("blank both", mapOf("LOCALAPPDATA" to " ", "APPDATA" to ""), "$fallback${File.separator}App"),
                Case("neither", emptyMap(), "$fallback${File.separator}App"),
            ),
        ) { data(it) }
    }

    @Test
    fun `windows config prefers APPDATA then LOCALAPPDATA then home AppData Roaming`() {
        val local = "C:\\Users\\u\\AppData\\Local"
        val roaming = "C:\\Users\\u\\AppData\\Roaming"
        val fallback = File(home, "AppData/Roaming").path
        check(
            "Windows 10",
            "APPDATA",
            listOf(
                Case("both", mapOf("LOCALAPPDATA" to local, "APPDATA" to roaming), "$roaming${File.separator}App"),
                Case("only local", mapOf("LOCALAPPDATA" to local), "$local${File.separator}App"),
                Case("empty roaming", mapOf("APPDATA" to "", "LOCALAPPDATA" to local), "$local${File.separator}App"),
                Case("blank both", mapOf("LOCALAPPDATA" to " ", "APPDATA" to ""), "$fallback${File.separator}App"),
                Case("neither", emptyMap(), "$fallback${File.separator}App"),
            ),
        ) { config(it) }
    }

    @Test
    fun `the override property wins on every OS and kind`() {
        listOf("Linux", "Mac OS X", "Windows 11").forEach { os ->
            val h = host(os, props = mapOf("app.dir" to "/forced/place"))
            AppDirLayout.entries.forEach { layout ->
                assertEquals(File("/forced/place"), data(h, layout, "app.dir"), "$os $layout")
                assertEquals(File("/forced/place"), config(h, layout, "app.dir"), "$os $layout")
            }
        }
    }

    @Test
    fun `an empty or blank override is ignored`() {
        listOf("", "  ").forEach { value ->
            val h = host("Linux", props = mapOf("app.dir" to value))
            assertEquals(File("$home/.local/share/app"), data(h, overrideProperty = "app.dir"))
            assertEquals(File("$home/.config/app"), config(h, overrideProperty = "app.dir"))
        }
    }

    @Test
    fun `an unset override or no property name leaves the convention path`() {
        assertEquals(File("$home/.local/share/app"), data(host("Linux"), overrideProperty = "app.dir"))
        val h = host("Linux", props = mapOf("app.dir" to "/forced"))
        assertEquals(File("$home/.local/share/app"), data(h, overrideProperty = null))
    }

    @Test
    fun `the leaf names are separate for xdg and native`() {
        assertEquals(File("$home/.local/share/app-cli"), appDataDir("app-cli", "App CLI", host = host("Linux")))
        assertEquals(
            File("$home/Library/Application Support/App CLI"),
            appDataDir("app-cli", "App CLI", host = host("Mac OS X")),
        )
    }

    @Test
    fun `resolving never creates the directory`() {
        val missing = File(System.getProperty("java.io.tmpdir"), "no-such-${System.nanoTime()}/dir")
        val h = host("Linux", props = mapOf("app.dir" to missing.path))
        data(h, overrideProperty = "app.dir")
        config(h, overrideProperty = "app.dir")
        assertEquals(false, missing.exists())
        assertEquals(false, missing.parentFile.exists())
    }
}
