import net.sigmabeta.sage.plugins.desktop.runtimeImageModules
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Links a runtime image with the JDK the tests run on, as Compose's `createRuntimeImage` does. Whether that JDK has a
 * `jmods` folder depends on its vendor, and only one without it (Temurin 25, which CI installs) refuses `jdk.jlink`.
 */
class DesktopRuntimeImageTest {
    private val jdk = File(System.getProperty("java.home"))

    private fun run(vararg command: String): String {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "$jdk (jmods: ${File(jdk, "jmods").isDirectory}): $output")
        return output
    }

    @Test
    fun `this JDK links every module the runtime image asks for`() {
        val modules = runtimeImageModules(run("$jdk/bin/java", "--list-modules"))
        val directory = Files.createTempDirectory("runtime-image").toFile()
        try {
            val image = File(directory, "runtime")
            run(
                "$jdk/bin/jlink",
                "--add-modules", modules.joinToString(","),
                "--strip-debug", "--no-header-files", "--no-man-pages",
                "--output", image.path,
            )

            assertEquals(modules.toSet(), run("$image/bin/java", "--list-modules").lines().map { it.substringBefore('@') }.filter(String::isNotBlank).toSet())
            assertTrue("java.desktop" in modules && "java.sql" in modules, modules.toString())
        } finally {
            directory.deleteRecursively()
        }
    }
}
