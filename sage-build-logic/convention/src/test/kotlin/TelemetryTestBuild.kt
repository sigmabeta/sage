import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/** The variables a build's Telemetry endpoint comes from, by their literal names: workflows and scripts set them. */
internal const val TELEMETRY_URL_VARIABLE = "SAGE_TELEMETRY_BUILD_URL"
internal const val TELEMETRY_TOKEN_VARIABLE = "SAGE_TELEMETRY_BUILD_TOKEN"

internal const val TEST_ENDPOINT = "https://collector.example.com/v1/logs"

/** Distinctive, so a search for it finds only leaks. */
internal const val TEST_TOKEN = "wt-0123-canary-4567"

internal val BOTH_VARIABLES = mapOf(TELEMETRY_URL_VARIABLE to TEST_ENDPOINT, TELEMETRY_TOKEN_VARIABLE to TEST_TOKEN)

/** A throwaway build in [dir] that runs with the configuration cache and its own build cache. */
internal class TelemetryTestBuild(name: String) {
    val dir: File = Files.createTempDirectory(name).toFile().also { it.deleteOnExit() }

    private val buildCache = File(dir, "test-build-cache")

    fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    /** Settings with [body] and a build cache of the test's own. */
    fun writeSettings(body: String) {
        write("settings.gradle.kts", body)
        File(dir, "settings.gradle.kts").appendText(
            """
            buildCache { local { directory = rootDir.resolve("test-build-cache") } }
            """.trimIndent() + "\n",
        )
    }

    private fun runner(arguments: Array<out String>, environment: Map<String, String>): GradleRunner =
        GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withEnvironment(CLEAN_ENVIRONMENT + environment)
            .withArguments(*arguments, "--configuration-cache", "--build-cache", "--stacktrace", *mavenMirrorArguments())

    fun run(vararg arguments: String, environment: Map<String, String> = emptyMap()): BuildResult =
        runner(arguments, environment).build()

    fun fail(vararg arguments: String, environment: Map<String, String> = emptyMap()): BuildResult =
        runner(arguments, environment).buildAndFail()

    /** The build cache entries that hold [text], looking inside each one and inside the zips and jars it holds. */
    fun buildCacheEntriesWith(text: String): List<String> = buildCacheEntries()
        .filter { entry -> GZIPInputStream(entry.inputStream()).use { holds(it.readBytes(), text) } }
        .map { it.name }

    /** Whether [text] is in [bytes], or in a file of a zip that starts anywhere in them. */
    private fun holds(bytes: ByteArray, text: String): Boolean {
        val content = bytes.toString(Charsets.ISO_8859_1)
        if (text in content) return true
        return generateSequence(content.indexOf(ZIP_ENTRY)) { content.indexOf(ZIP_ENTRY, it + 1) }
            .takeWhile { it >= 0 }
            .any { start ->
                // Each zip entry is found by its own header, so only the first one is read from here.
                val file = ZipInputStream(ByteArrayInputStream(bytes, start, bytes.size - start)).use { zip ->
                    zip.nextEntry?.let { zip.readBytes() }
                }
                file != null && text in file.toString(Charsets.ISO_8859_1)
            }
    }

    fun buildCacheEntries(): List<File> =
        buildCache.walk().filter { it.isFile && it.name.matches(Regex("[0-9a-f]{32}")) }.toList()

    /** Gradle's own records of the build (task inputs, the configuration cache, …) that hold [text] in readable form. */
    fun gradleStateWith(text: String): List<String> = dir.walk()
        .filter { it.isDirectory && it.name == ".gradle" }
        .flatMap { it.walk() }
        .filter { it.isFile && text in it.readBytes().toString(Charsets.ISO_8859_1) }
        .map { it.relativeTo(dir).path }
        .toList()

    private companion object {
        /** What every file in a zip starts with. */
        const val ZIP_ENTRY = "PK\u0003\u0004"

        /** This process's environment without what the versioning, the build info and the Telemetry endpoint read. */
        val CLEAN_ENVIRONMENT: Map<String, String> = System.getenv().filterKeys {
            it !in setOf("CI", "SAGE_RELEASE", "SAGE_NIGHTLY_DATE", "GITHUB_REF_TYPE", "GITHUB_REF_NAME", "SAGE_BRANCH") &&
                !it.startsWith("SAGE_TELEMETRY_")
        }
    }
}
