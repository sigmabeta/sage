import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import java.util.jar.JarFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Real builds of a JVM service module (plain `java` and `application`: no Kotlin, Compose or Multiplatform) in a
 * throwaway git repository, all with the configuration cache on. As in `SageDesktopAppBuildTest`, a passing run shows
 * no plugin started git while the build configured, and a new tag that reuses the cached configuration and still
 * reaches the jar shows the version is read only when a task needs it.
 */
class SageJvmAppBuildTest {
    private val dir: File = Files.createTempDirectory("jvm-app-build").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    private fun git(vararg args: String) {
        val process = ProcessBuilder(listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false") + args)
            .directory(dir)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.toList()} failed: $output" }
    }

    private fun commitAndTag(tag: String) {
        File(dir, "history.txt").appendText("$tag\n")
        git("add", "-A")
        git("commit", "-q", "-m", tag)
        git("tag", tag)
    }

    private fun project() {
        write("settings.gradle.kts", """rootProject.name = "service"""")
        write(
            "build.gradle.kts",
            """
            plugins {
                java
                application
                id("sage.jvm.app")
            }

            application {
                mainClass = "com.example.service.Main"
            }
            """,
        )
        write(".gitignore", ".gradle/\nbuild/\n")
        git("init", "-q")
        commitAndTag("1.2.0")
    }

    /** The environment without the variables that would change the mode or the branch digit. */
    private val environment: Map<String, String> = System.getenv().filterKeys {
        it !in setOf("CI", "SAGE_BRANCH", "GITHUB_REF_NAME", "SAGE_RELEASE", "SAGE_NIGHTLY_DATE")
    }

    private fun runner(arguments: Array<out String>, environment: Map<String, String>): GradleRunner =
        GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withEnvironment(this.environment + environment)
            .withArguments(*arguments, "--configuration-cache", "--stacktrace", *mavenMirrorArguments())

    private fun run(vararg arguments: String, environment: Map<String, String> = emptyMap()): BuildResult =
        runner(arguments, environment).build()

    private fun fail(vararg arguments: String, environment: Map<String, String> = emptyMap()): BuildResult =
        runner(arguments, environment).buildAndFail()

    private fun implementationVersion(jar: File): String? =
        JarFile(jar).use { it.manifest.mainAttributes.getValue("Implementation-Version") }

    private val installedJar: File get() = File(dir, "build/install/service/lib/service.jar")

    @Test
    fun `a release installs a jar stamped with the tag, and a new tag reuses the cached configuration`() {
        project()
        run("installDist", RELEASE)
        assertEquals("1.2.0", implementationVersion(installedJar))

        commitAndTag("1.3.0")
        val second = run("installDist", RELEASE)

        assertTrue("Reusing configuration cache." in second.output, second.output)
        assertEquals(TaskOutcome.SUCCESS, second.task(":jar")?.outcome, "a new version rebuilds the jar")
        assertEquals("1.3.0", implementationVersion(installedJar))
    }

    @Test
    fun `a dev build needs no git, and a nightly states its date`() {
        project()
        File(dir, ".git").deleteRecursively()

        run("jar")
        assertEquals("0.0.0-dev", implementationVersion(File(dir, "build/libs/service.jar")))

        run("jar", environment = mapOf("SAGE_NIGHTLY_DATE" to "261210"))
        assertEquals("261210", implementationVersion(File(dir, "build/libs/service.jar")))
    }

    @Test
    fun `a release past its tag fails the jar, and a dev build of the same commit doesn't care`() {
        project()
        File(dir, "history.txt").appendText("after\n")
        git("add", "-A")
        git("commit", "-q", "-m", "after the tag")

        val failed = fail("jar", RELEASE)
        assertTrue("1 commit(s) after tag '1.2.0'" in failed.output, failed.output)
        run("jar")
    }

    @Test
    fun `printAppVersion prints the desktop version without --platform`() {
        project()

        val lines = run("-q", "printAppVersion", RELEASE).output.trim().lines()

        assertEquals("name=1.2.0", lines.first(), lines.toString())
        assertTrue(lines.any { it.startsWith("code=") && it.endsWith("27") }, "platform digit 2 on a release branch digit 7: $lines")
        assertEquals("name=0.0.0-dev", run("-q", "printAppVersion", "--platform=web").output.trim().lines().first())
    }

    private companion object {
        /** Makes the build a release. */
        const val RELEASE = "-Psage.versioning.release=true"
    }
}
