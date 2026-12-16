import net.sigmabeta.sage.plugins.versioning.PrintAppVersion
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.jvm.tasks.Jar
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SageJvmAppPluginTest {
    private fun tempDir(): File = Files.createTempDirectory("jvm-app").toFile().also { it.deleteOnExit() }

    private fun git(dir: File, vararg args: String) {
        val process = ProcessBuilder(listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false") + args)
            .directory(dir)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.toList()} failed: $output" }
    }

    private fun commitAndTag(dir: File, tag: String) {
        File(dir, "file.txt").appendText(tag)
        git(dir, "add", "file.txt")
        git(dir, "commit", "-q", "-m", tag)
        git(dir, "tag", tag)
    }

    /** A JVM app module in [dir], with [before] applied ahead of `sage.jvm.app` and [after] behind it. */
    private fun jvmApp(dir: File = tempDir(), before: List<String> = listOf("java"), after: List<String> = emptyList()): Project =
        ProjectBuilder.builder().withProjectDir(dir).withName("app").build().also { project ->
            before.forEach { project.pluginManager.apply(it) }
            project.pluginManager.apply("sage.jvm.app")
            after.forEach { project.pluginManager.apply(it) }
        }

    private fun Project.jar(name: String = "jar"): Jar = tasks.getByName(name) as Jar

    /** The jar's `Implementation-Version`, read as Gradle reads it when it writes the manifest. */
    private fun Jar.implementationVersion(): Any? = when (val value = manifest.attributes["Implementation-Version"]) {
        is Provider<*> -> value.get()
        else -> value
    }

    @Test
    fun `the plugin applies the versioning plugin, and printAppVersion prints the desktop version by default`() {
        val project = jvmApp()

        assertTrue(project.pluginManager.hasPlugin("sage.app.versioning"))
        assertEquals("desktop", (project.tasks.getByName("printAppVersion") as PrintAppVersion).platform.get())
    }

    @Test
    fun `a dev build stamps the jar with the dev version, and leaves the project version and file name alone`() {
        val project = jvmApp()

        assertEquals("0.0.0-dev", project.jar().implementationVersion())
        assertEquals(Project.DEFAULT_VERSION, project.version)
        assertEquals("app.jar", project.jar().archiveFileName.get())
    }

    @Test
    fun `a nightly stamps the jar with its date`() {
        val dir = tempDir().also { File(it, "gradle.properties").writeText("sage.versioning.nightly=260105\n") }
        val project = jvmApp(dir)

        assertEquals("260105", project.jar().implementationVersion())
    }

    @Test
    fun `a release stamps the jar with the tag, read when asked, not when the build configured`() {
        val dir = tempDir().also { dir ->
            git(dir, "init", "-q")
            File(dir, "gradle.properties").writeText("sage.versioning.release=true\n")
            commitAndTag(dir, "2.3.0")
        }
        val project = jvmApp(dir)
        val jar = project.jar()

        commitAndTag(dir, "2.4.0")

        assertEquals("2.4.0", jar.implementationVersion())
        assertEquals("2.4.0", jar.inputs.properties["sageImplementationVersion"])
    }

    @Test
    fun `every jar is stamped, whichever plugin came first`() {
        val project = jvmApp(before = emptyList(), after = listOf("java", "application"))
        project.tasks.register("extraJar", Jar::class.java)

        assertEquals("0.0.0-dev", project.jar().implementationVersion())
        assertEquals("0.0.0-dev", project.jar("extraJar").implementationVersion())
    }

    @Test
    fun `a project version the module sets still names its archives`() {
        val project = jvmApp()

        project.version = "9.9.9"

        assertEquals("app-9.9.9.jar", project.jar().archiveFileName.get())
        // The manifest states the build's version.
        assertEquals("0.0.0-dev", project.jar().implementationVersion())
    }
}
