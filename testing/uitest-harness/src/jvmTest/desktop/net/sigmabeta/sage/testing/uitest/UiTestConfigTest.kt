package net.sigmabeta.sage.testing.uitest

import net.sigmabeta.sage.list.WidthClass
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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

    @Test
    fun `the viewport sets the scene width, height and density`() {
        val config = config(null, "sage.uitest.viewport" to "1080x2400@2.625")

        assertEquals(1080, config.sceneWidthPx)
        assertEquals(2400, config.sceneHeightPx)
        assertEquals(2.625f, config.density)
        assertEquals(1080f / 2.625f, config.layoutWidthDp)
        assertEquals(WidthClass.COMPACT, config.layoutWidthClass)
    }

    @Test
    fun `without a viewport the scene keeps the default size and density`() {
        val config = config()

        assertNull(config.sceneWidthPx)
        assertNull(config.sceneHeightPx)
        assertNull(config.density)
        assertEquals(1024f, config.layoutWidthDp)
        assertEquals(WidthClass.EXPANDED, config.layoutWidthClass)
    }

    @Test
    fun `an app's own viewport property works once it passes its prefix`() {
        val own = arrayOf("example.uitest.viewport" to "720x1280@2")

        val config = config("example.uitest", *own)
        assertEquals(720, config.sceneWidthPx)
        assertEquals(1280, config.sceneHeightPx)
        assertEquals(2f, config.density)
        assertNull(config(null, *own).sceneWidthPx)
    }

    @Test
    fun `SAGE's viewport wins over the app's`() {
        val config = config(
            "example.uitest",
            "example.uitest.viewport" to "720x1280@2",
            "sage.uitest.viewport" to "1440x2960@3.5",
        )

        assertEquals(1440, config.sceneWidthPx)
        assertEquals(2960, config.sceneHeightPx)
        assertEquals(3.5f, config.density)
    }

    @Test
    fun `a blank viewport counts as unset`() {
        val config = config(
            "example.uitest",
            "sage.uitest.viewport" to " ",
            "example.uitest.viewport" to "720x1280@2",
        )

        assertEquals(720, config.sceneWidthPx)
    }

    @Test
    fun `a malformed or non-positive viewport is ignored`() {
        val invalid = listOf(
            "1080x2400",
            "1080X2400@2.625",
            "0x2400@2.625",
            "1080x0@2.625",
            "1080x2400@0",
            "1080x2400@-1",
            "1080x2400@soon",
            "-1080x2400@2",
            "1080x2400@2.625@3",
            "not a viewport",
        )
        for (value in invalid) {
            val config = config(null, "sage.uitest.viewport" to value)
            assertNull(config.sceneWidthPx, value)
            assertNull(config.sceneHeightPx, value)
            assertNull(config.density, value)
        }
    }

    @Test
    fun `the layout width class follows the scene width in dp`() {
        assertEquals(WidthClass.COMPACT, UiTestConfig(File("/out"), sceneWidthPx = 599, density = 1f).layoutWidthClass)
        assertEquals(WidthClass.MEDIUM, UiTestConfig(File("/out"), sceneWidthPx = 600, density = 1f).layoutWidthClass)
        assertEquals(WidthClass.MEDIUM, UiTestConfig(File("/out"), sceneWidthPx = 839, density = 1f).layoutWidthClass)
        assertEquals(WidthClass.EXPANDED, UiTestConfig(File("/out"), sceneWidthPx = 840, density = 1f).layoutWidthClass)
    }

    private companion object {
        val KEYS = listOf("sage.uitest", "example.uitest").flatMap {
            listOf("$it.artifactDir", "$it.actionDelayMs", "$it.viewport")
        }
    }
}
