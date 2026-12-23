import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersion
import net.sigmabeta.sage.plugins.versioning.releaseAppVersion
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Real builds of a desktop app module in a throwaway git repository, all with the configuration cache on: releases
 * (`-Psage.versioning.release=true`, [RELEASE]) read the tag, nightlies and dev builds don't read git for the version.
 *
 * Two things together show git never runs while the build configures:
 *
 * - The configuration cache fails a build that starts an external process while configuring, so every run here
 *   passing means no plugin launched git (or anything else) then.
 * - After a new commit and tag, the next run reuses the cached configuration and still reads the new version. Had
 *   the version been read while configuring (through a value source), it would be an input of the cache entry and
 *   the new tag would have discarded it.
 */
class SageDesktopAppBuildTest {
    private val dir: File = Files.createTempDirectory("desktop-app-build").toFile().also { it.deleteOnExit() }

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

    private fun project(buildScript: String = DESKTOP_APP) {
        write("settings.gradle.kts", """rootProject.name = "app"""")
        // No stdlib dependency: nothing here compiles, and the builds then need no repository.
        write("gradle.properties", "kotlin.stdlib.default.dependency=false")
        write("build.gradle.kts", buildScript)
        write(".gitignore", ".gradle/\nbuild/\n.kotlin/\n")
        git("init", "-q")
        commitAndTag("1.2.0")
    }

    /** The environment without the variables that would change the mode, the branch digit or the build info. */
    private val environment: Map<String, String> = System.getenv().filterKeys {
        it !in setOf("CI", "SAGE_BRANCH", "GITHUB_REF_NAME", "SAGE_RELEASE", "SAGE_NIGHTLY_DATE") &&
            !it.startsWith("SAGE_DESKTOP_BUILD")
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

    private fun BuildResult.versionLines(): Map<String, String> = output.lines()
        .filter { line -> listOf("name=", "code=", "packageVersion=").any(line::startsWith) }
        .associate { it.substringBefore('=') to it.substringAfter('=') }

    private fun expected(describe: String, platform: AppPlatform): AppVersion = releaseAppVersion(describe, platform) { null }

    private fun buildInfo(): String = File(dir, "build/generated/desktopBuildInfo/com/example/desktop/DesktopBuildInfo.kt").readText()

    @Test
    fun `printAppVersion prints each platform's release version as key=value lines`() {
        project()

        AppPlatform.entries.forEach { platform ->
            val version = expected("1.2.0-0-g0000000", platform)
            assertEquals(
                mapOf("name" to "1.2.0", "code" to version.code.toString(), "packageVersion" to "1.2.0"),
                run("-q", "printAppVersion", "--platform=${platform.name.lowercase()}", RELEASE).versionLines(),
                platform.name,
            )
        }
    }

    @Test
    fun `printAppVersion prints each platform's nightly and dev version`() {
        project()
        val nightly = mapOf("SAGE_NIGHTLY_DATE" to "261210")

        AppPlatform.entries.forEach { platform ->
            val option = "--platform=${platform.name.lowercase()}"
            assertEquals(
                mapOf("name" to "261210", "code" to "261210${platform.digit}", "packageVersion" to "26.12.10"),
                run("-q", "printAppVersion", option, environment = nightly).versionLines(),
                platform.name,
            )
            assertEquals(
                mapOf("name" to "0.0.0-dev", "code" to "1", "packageVersion" to "1.0.0"),
                run("-q", "printAppVersion", option).versionLines(),
                platform.name,
            )
        }
    }

    @Test
    fun `a release past its tag fails printAppVersion and the build info, as the build does`() {
        project()
        File(dir, "history.txt").appendText("after\n")
        git("add", "-A")
        git("commit", "-q", "-m", "after the tag")

        assertTrue("1 commit(s) after tag '1.2.0'" in fail("printAppVersion", "--platform=web", RELEASE).output)
        assertTrue("1 commit(s) after tag '1.2.0'" in fail("generateDesktopBuildInfo", RELEASE).output)
        // A dev build of the same commit doesn't care.
        assertEquals("0.0.0-dev", run("printAppVersion", "--platform=web").versionLines()["name"])
    }

    @Test
    fun `overrides version a release built without git, which fails without them`() {
        project()
        File(dir, ".git").deleteRecursively()

        val failed = fail("generateDesktopBuildInfo", RELEASE)
        assertTrue("no X.Y.Z tag is reachable from HEAD" in failed.output, failed.output)

        run(
            "generateDesktopBuildInfo",
            RELEASE,
            environment = mapOf("SAGE_DESKTOP_BUILD_VERSION" to "3.1.0", "SAGE_DESKTOP_BUILD_VERSION_CODE" to "310990027"),
        )
        assertTrue("    val VERSION_NAME: String = \"3.1.0\"\n" in buildInfo() && "    val VERSION_CODE: Int = 310990027\n" in buildInfo(), buildInfo())
    }

    @Test
    fun `a release and a nightly at once, or a bad nightly date, fail the build`() {
        project()

        val both = fail("printAppVersion", "--platform=desktop", RELEASE, environment = mapOf("SAGE_NIGHTLY_DATE" to "261210"))
        assertTrue("both SAGE_RELEASE=true and a nightly date" in both.output, both.output)
        val badDate = fail("printAppVersion", "--platform=desktop", environment = mapOf("SAGE_NIGHTLY_DATE" to "261332"))
        assertTrue("'261332'" in badDate.output && "not a calendar date" in badDate.output, badDate.output)
    }

    @Test
    fun `printAppVersion prints the output alone under -q`() {
        project()

        val output = run("-q", "printAppVersion", "--platform=web", RELEASE).output.trim()

        assertEquals(listOf("name=", "code=", "packageVersion="), output.lines().map { it.substringBefore('=') + "=" }, output)
    }

    @Test
    fun `a new tag reuses the cached configuration and prints the new version`() {
        project()
        assertEquals("1.2.0", run("printAppVersion", "--platform=desktop", RELEASE).versionLines()["name"])

        commitAndTag("1.3.0")
        val second = run("printAppVersion", "--platform=desktop", RELEASE)

        assertTrue("Reusing configuration cache." in second.output, second.output)
        assertEquals("1.3.0", second.versionLines()["name"])
        assertEquals(expected("1.3.0-0-g0000000", AppPlatform.Desktop).code.toString(), second.versionLines()["code"])
    }

    @Test
    fun `the build info is generated from the tag, and a new tag reuses the cached configuration`() {
        project()
        run("generateDesktopBuildInfo", RELEASE)
        assertTrue("    val VERSION_NAME: String = \"1.2.0\"\n" in buildInfo(), buildInfo())

        commitAndTag("1.3.0")
        val second = run("generateDesktopBuildInfo", RELEASE)

        assertTrue("Reusing configuration cache." in second.output, second.output)
        assertEquals(TaskOutcome.SUCCESS, second.task(":generateDesktopBuildInfo")?.outcome)
        assertTrue("    val VERSION_NAME: String = \"1.3.0\"\n" in buildInfo(), buildInfo())
        assertTrue("    val BUILD_BRANCH: String = \"" in buildInfo(), buildInfo())
    }

    @Test
    fun `an environment variable wins over a Gradle property, which wins over git`() {
        project()

        run(
            "generateDesktopBuildInfo",
            RELEASE,
            "-Psage.desktop.build.version=from-property",
            "-Psage.desktop.build.branch=property-branch",
            "-Psage.desktop.build.versionCode=41",
            environment = mapOf("SAGE_DESKTOP_BUILD_VERSION" to "from-environment", "SAGE_DESKTOP_BUILD_TIME_MS" to "1234"),
        )

        val info = buildInfo()
        assertTrue("    val VERSION_NAME: String = \"from-environment\"\n" in info, info)
        assertTrue("    val VERSION_CODE: Int = 41\n" in info, info)
        assertTrue("    val BUILD_BRANCH: String = \"property-branch\"\n" in info, info)
        assertTrue("    val BUILD_TIME_MS: Long? = 1234L\n" in info, info)
        // Not overridden, so from git.
        assertTrue(Regex("""    val BUILD_COMMIT: String = "[0-9a-f]{7,}"""").containsMatchIn(info), info)
    }

    @Test
    fun `the packaging tasks' version is read when a task needs it, and a new tag reuses the cached configuration`() {
        // Scheduling Compose's own packaging tasks would make the cache resolve their tool jars, which needs a
        // repository; a task reading the version from one of them shows the same thing without one.
        project(DESKTOP_APP + PRINT_PACKAGE_VERSION)
        assertEquals("1.2.0", run("printPackageVersion", RELEASE).versionLines()["packageVersion"])

        commitAndTag("1.3.0")
        val second = run("printPackageVersion", RELEASE)

        assertTrue("Reusing configuration cache." in second.output, second.output)
        assertEquals("1.3.0", second.versionLines()["packageVersion"])
    }

    @Test
    fun `the runtime image's modules are listed when a task needs them, from a cached configuration too`() {
        project(DESKTOP_APP + PRINT_RUNTIME_MODULES)

        val first = run("printRuntimeModules")
        val second = run("printRuntimeModules")

        assertTrue("Reusing configuration cache." in second.output, second.output)
        listOf(first, second).forEach { result ->
            val modules = result.output.lines().single { it.startsWith("modules=") }.substringAfter('=').split(' ')
            assertTrue("java.base" in modules && "java.desktop" in modules && "java.sql" in modules, modules.toString())
            assertTrue("jdk.jlink" !in modules && "jdk.jpackage" !in modules, modules.toString())
        }
    }

    @Test
    fun `an app without packaging, or without Compose, still builds its version`() {
        project(
            """
            plugins {
                id("org.jetbrains.kotlin.jvm")
                id("sage.desktop.app")
            }

            sageDesktopApp {
                buildInfoPackage.set("com.example.desktop")
            }
            """,
        )

        run("generateDesktopBuildInfo", RELEASE)

        assertTrue("    val VERSION_NAME: String = \"1.2.0\"\n" in buildInfo(), buildInfo())
    }

    private companion object {
        /** Makes the build a release. */
        const val RELEASE = "-Psage.versioning.release=true"

        val DESKTOP_APP = """
            plugins {
                id("org.jetbrains.kotlin.jvm")
                id("org.jetbrains.kotlin.plugin.compose")
                id("org.jetbrains.compose")
                id("sage.desktop.app")
            }

            sageDesktopApp {
                buildInfoPackage.set("com.example.desktop")
            }

            compose.desktop.application {
                mainClass = "com.example.desktop.MainKt"
                nativeDistributions {
                    targetFormats(
                        org.jetbrains.compose.desktop.application.dsl.TargetFormat.Deb,
                        org.jetbrains.compose.desktop.application.dsl.TargetFormat.Dmg,
                        org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi,
                    )
                }
            }
        """

        /** A task that prints `createDistributable`'s package version when it runs. Compose registers that task once the script has run. */
        val PRINT_PACKAGE_VERSION = """

            afterEvaluate {
                val packageVersion = tasks.named<org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask>("createDistributable")
                    .flatMap { it.packageVersion }
                tasks.register("printPackageVersion") {
                    inputs.property("packageVersion", packageVersion)
                    doLast { println("packageVersion=" + packageVersion.get()) }
                }
            }
        """

        /** A task that prints `createRuntimeImage`'s modules when it runs, without the jars scheduling that task needs. */
        val PRINT_RUNTIME_MODULES = """

            afterEvaluate {
                val runtimeModules = tasks.named<org.jetbrains.compose.desktop.application.tasks.AbstractJLinkTask>("createRuntimeImage")
                    .flatMap { it.modules }
                tasks.register("printRuntimeModules") {
                    inputs.property("runtimeModules", runtimeModules)
                    doLast { println("modules=" + runtimeModules.get().joinToString(" ")) }
                }
            }
        """
    }
}
