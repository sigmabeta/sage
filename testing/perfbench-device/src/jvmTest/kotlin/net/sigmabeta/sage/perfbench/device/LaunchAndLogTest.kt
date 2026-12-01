package net.sigmabeta.sage.perfbench.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LaunchAndLogTest {
    @Test
    fun deepLinkNamesThePackageExplicitlyAndLeavesTheUriUnquoted() {
        val start = StartPoint.DeepLink("browse/list")
        val command = launchCommand("com.example.app.benchmark", "example", emptyMap(), start)
        assertEquals(
            "am start -W -f 0x10008000 -a android.intent.action.VIEW -d example://browse/list " +
                "-p com.example.app.benchmark",
            command,
        )
    }

    @Test
    fun launcherStartIsAnExplicitComponent() {
        val command = launchCommand(
            "com.example.app",
            null,
            mapOf("hook" to "demo"),
            StartPoint.Launcher,
            "com.example.app.MainActivity",
        )
        assertEquals(
            "am start -W -f 0x10008000 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " +
                "--es hook demo -n com.example.app/com.example.app.MainActivity",
            command,
        )
    }

    @Test
    fun launcherStartWithoutActivityFailsClearly() {
        val failure = assertFailsWith<IllegalArgumentException> {
            launchCommand("p", null, emptyMap(), StartPoint.Launcher)
        }
        assertEquals("A launcher start needs BenchApp.launcherActivity", failure.message)
    }

    @Test
    fun amErrorOutputIsAFailure() {
        assertEquals("Error: Activity class does not exist.", launchFailure("Error: Activity class does not exist.\n"))
        assertEquals(null, launchFailure("Starting: Intent\nStatus: ok\n"))
    }

    @Test
    fun deepLinkWithoutSchemeFails() {
        assertFailsWith<IllegalArgumentException> { launchCommand("p", null, emptyMap(), StartPoint.DeepLink("x")) }
    }

    @Test
    fun progressLines() {
        assertEquals("[bench] begin test=t", beginTestLine("t"))
        assertEquals("[bench] end test=t ms=12", endTestLine("t", 12))
        assertEquals(
            "[bench] begin section=ui.a axis=ui",
            sectionLine("begin", "ui.a", listOf("axis" to "ui"), null),
        )
        assertEquals("[bench] end section=ui.a ms=9", sectionLine("end", "ui.a", emptyList(), 9))
    }
}
