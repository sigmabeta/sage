import net.sigmabeta.sage.plugins.desktop.PackageOs
import net.sigmabeta.sage.plugins.desktop.hostPackageOs
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Real Linux app images and rpms of a small desktop app, with the configuration cache on: the `build-info.properties`
 * they install. The app is Java without dependencies, so the builds fetch little and compile no Kotlin. Other hosts
 * skip these tests, and a Linux host without `rpmbuild` skips the rpm's.
 */
class SageDesktopAppBuildInfoFileBuildTest {
    private val dir: File = tempDir("desktop-build-info-file")

    private fun tempDir(name: String): File = Files.createTempDirectory(name).toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    /** The app, in a repository with one commit on `main`. */
    private fun project() {
        assumeTrue("The packages are Linux's", hostPackageOs() == PackageOs.Linux)
        write("settings.gradle.kts", """rootProject.name = "app"""")
        write("gradle.properties", "kotlin.stdlib.default.dependency=false")
        write(
            "build.gradle.kts",
            """
            import org.jetbrains.compose.desktop.application.dsl.TargetFormat

            plugins {
                id("org.jetbrains.kotlin.jvm")
                id("org.jetbrains.kotlin.plugin.compose")
                id("org.jetbrains.compose")
                id("sage.desktop.app")
            }

            repositories { mavenCentral() }

            // Nothing here is Kotlin but the generated build info, which would need the standard library.
            tasks.compileKotlin { enabled = false }

            sageDesktopApp { buildInfoPackage.set("com.example.desktop") }

            compose.desktop.application {
                mainClass = "com.example.desktop.Main"
                nativeDistributions {
                    targetFormats(TargetFormat.Rpm)
                    packageName = "demo"
                    modules = arrayListOf("java.base")
                }
            }
            """,
        )
        write(
            "src/main/java/com/example/desktop/Main.java",
            """
            package com.example.desktop;

            public class Main {
                public static void main(String[] args) {}
            }
            """,
        )
        write(".gitignore", ".gradle/\nbuild/\n.kotlin/")
        git("init", "-q", "-b", "main")
        commit("first", epochSeconds = 1_700_000_000)
    }

    private fun output(vararg command: String, environment: Map<String, String> = emptyMap(), directory: File = dir): String {
        val process = ProcessBuilder(*command).directory(directory).redirectErrorStream(true).also { it.environment() += environment }.start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "${command.toList()} failed: $output" }
        return output.trim()
    }

    private fun git(vararg args: String, environment: Map<String, String> = emptyMap()): String = output(
        *(arrayOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false") + args),
        environment = environment,
    )

    private fun commit(message: String, epochSeconds: Long) {
        File(dir, "history.txt").appendText("$message\n")
        git("add", "-A")
        git("commit", "-q", "-m", message, environment = mapOf("GIT_COMMITTER_DATE" to "$epochSeconds +0000"))
    }

    private fun head(): String = git("rev-parse", "HEAD").also { check(it.length == 40) { it } }

    private fun run(vararg arguments: String, projectDir: File = dir, environment: Map<String, String> = emptyMap()): BuildResult =
        GradleRunner.create()
            .withProjectDir(projectDir)
            .withPluginClasspath()
            .withEnvironment(CLEAN_ENVIRONMENT + environment)
            .withArguments(*arguments, "--configuration-cache", "--stacktrace", *mavenMirrorArguments())
            .build()

    /** The app image the Linux packages install, without a Java runtime. */
    private fun systemJvmImage(projectDir: File = dir, variant: String = "main"): File =
        File(projectDir, "build/compose/system-jvm-app-image/$variant/demo")

    private fun File.buildInfo(): String = File(this, INSTALLED_PATH).readText()

    @Test
    fun `the bundled-runtime and the system-JVM app image hold the full commit, and a new commit reuses the configuration`() {
        project()
        val bundled = File(dir, "build/compose/binaries/main/app/demo")
        run("prepareSystemJvmAppImage")
        val first = "branch=main\ncommit=${head()}\ncommitTimeMs=1700000000000\n"
        listOf(bundled, systemJvmImage()).forEach { image ->
            assertEquals(first, image.buildInfo(), "$image")
            val permissions = Files.getPosixFilePermissions(File(image, INSTALLED_PATH).toPath())
            assertEquals("rw-r--r--", PosixFilePermissions.toString(permissions), "$image")
        }

        commit("second", epochSeconds = 1_700_000_100)
        val second = run("prepareSystemJvmAppImage")

        assertTrue("Reusing configuration cache." in second.output, second.output)
        listOf(bundled, systemJvmImage()).forEach { image ->
            assertEquals("branch=main\ncommit=${head()}\ncommitTimeMs=1700000100000\n", image.buildInfo(), "$image")
        }
    }

    @Test
    fun `a detached worktree packages its own commit, not the main checkout's`() {
        project()
        val first = head()
        val worktree = File(tempDir("desktop-build-info-worktree"), "app")
        git("worktree", "add", "-q", "--detach", worktree.absolutePath)
        commit("second", epochSeconds = 1_700_000_100)

        run("prepareSystemJvmAppImage", projectDir = worktree)

        val buildInfo = systemJvmImage(worktree).buildInfo()
        assertTrue("\ncommit=$first\n" in buildInfo, buildInfo)
        assertNotEquals(first, head())
    }

    @Test
    fun `a checkout without git states that the commit is unknown, unless an override supplies it`() {
        project()
        File(dir, ".git").deleteRecursively()

        run("prepareSystemJvmAppImage")
        assertEquals("branch=unknown\ncommit=unknown\n", systemJvmImage().buildInfo())

        run("prepareSystemJvmAppImage", environment = mapOf("SAGE_DESKTOP_BUILD_COMMIT" to OVERRIDE))
        assertEquals("branch=unknown\ncommit=$OVERRIDE\n", systemJvmImage().buildInfo())
    }

    @Test
    fun `a debug and a release rpm install the full commit, readable by every user`() {
        project()
        assumeTrue("No rpmbuild", System.getenv("PATH").split(':').any { File(it, "rpmbuild").canExecute() })

        run("packageRpm", "packageReleaseRpm")

        listOf("main", "main-release").forEach { variant ->
            val rpm = File(dir, "build/compose/binaries/$variant/rpm").listFiles().orEmpty().single { it.extension == "rpm" }
            val listed = output("rpm", "-qplv", rpm.absolutePath).lines().single { it.endsWith("/build-info.properties") }
            assertTrue(listed.startsWith("-rw-r--r--") && listed.endsWith(" /opt/demo/$INSTALLED_PATH"), listed)
            val installed = tempDir("desktop-build-info-rpm")
            output("sh", "-c", "rpm2cpio \"\$1\" | cpio -idm --quiet", "sh", rpm.absolutePath, directory = installed)
            val buildInfo = File(installed, "opt/demo").buildInfo()
            assertEquals("branch=main\ncommit=${head()}\ncommitTimeMs=1700000000000\n", buildInfo, variant)
        }
    }

    private companion object {
        /** Where the file is under the package's folder, `/opt/<package>`: documented, for other programs to read. */
        const val INSTALLED_PATH = "lib/build-info.properties"
        const val OVERRIDE = "0123456789abcdef0123456789abcdef01234567"

        /** This process's environment without what the versioning and the build info read. */
        val CLEAN_ENVIRONMENT: Map<String, String> = System.getenv().filterKeys {
            it !in setOf("SAGE_RELEASE", "SAGE_NIGHTLY_DATE", "GITHUB_REF_TYPE", "GITHUB_REF_NAME", "SAGE_BRANCH") &&
                !it.startsWith("SAGE_DESKTOP_BUILD")
        }
    }
}
