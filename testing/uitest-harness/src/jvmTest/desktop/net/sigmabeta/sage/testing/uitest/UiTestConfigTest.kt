package net.sigmabeta.sage.testing.uitest

import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** On the desktop the configuration comes from system properties, which the Gradle plugin sets. */
class UiTestConfigTest {
    private val saved = KEYS.associateWith { System.getProperty(it) }

    @AfterTest
    fun restore() = saved.forEach { (key, value) ->
        if (value == null) System.clearProperty(key) else System.setProperty(key, value)
    }

    private fun config(prefix: String? = null, vararg properties: Pair<String, String>): UiTestConfig {
        KEYS.forEach(System::clearProperty)
        properties.forEach { (key, value) -> System.setProperty(key, value) }
        return UiTestConfig.fromPlatform(prefix)
    }

    @Test
    fun `the Gradle plugin's directory is where artifacts go`() {
        assertEquals(File("/out/here"), config(null, "sage.uitest.artifactDir" to "/out/here").artifactDir)
    }

    @Test
    fun `without the plugin artifacts go to the temporary directory`() {
        assertEquals(File(System.getProperty("java.io.tmpdir"), "sage-uitest"), config().artifactDir)
    }

    @Test
    fun `an app's own property names work once it passes its prefix`() {
        val own = arrayOf("example.uitest.artifactDir" to "/own", "example.uitest.actionDelayMs" to "20")

        assertEquals(UiTestConfig(File("/own"), 20.milliseconds), config("example.uitest", *own))
        assertEquals(Duration.ZERO, config(null, *own).actionDelay)
    }

    @Test
    fun `SAGE's names win over the app's`() {
        val config = config(
            "example.uitest",
            "example.uitest.artifactDir" to "/own",
            "sage.uitest.artifactDir" to "/neutral",
            "example.uitest.actionDelayMs" to "20",
            "sage.uitest.actionDelayMs" to "10",
        )

        assertEquals(UiTestConfig(File("/neutral"), 10.milliseconds), config)
    }

    @Test
    fun `a blank value counts as unset`() {
        val config = config(
            "example.uitest",
            "sage.uitest.actionDelayMs" to " ",
            "example.uitest.actionDelayMs" to "20",
        )

        assertEquals(20.milliseconds, config.actionDelay)
    }

    @Test
    fun `a delay that is missing, negative, zero or not a number is no delay`() {
        assertEquals(Duration.ZERO, config().actionDelay)
        for (value in listOf("0", "-5", "soon", "1.5", "")) {
            assertEquals(Duration.ZERO, config(null, "sage.uitest.actionDelayMs" to value).actionDelay, value)
        }
        assertEquals(1.milliseconds, config(null, "sage.uitest.actionDelayMs" to "1").actionDelay)
    }

    private companion object {
        val KEYS = listOf("sage.uitest", "example.uitest").flatMap { listOf("$it.artifactDir", "$it.actionDelayMs") }
    }
}
