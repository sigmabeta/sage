import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Real builds of an app module with `sage.android.app`'s `build-info.properties` asset, with the configuration cache
 * and isolated projects on: the asset each variant packages, and which tasks a new commit reruns.
 */
class SageAndroidAppBuildInfoAssetBuildTest {
    private val dir: File = Files.createTempDirectory("build-info-asset").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    /** An app module with a third build type made from `release`, in a repository with one commit on `main`. */
    private fun project(sageAndroidApp: String = "") {
        val sdk = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }
        write("local.properties", "sdk.dir=$sdk")
        write(
            "gradle.properties",
            """
            android.useAndroidX=true
            org.gradle.jvmargs=-Xmx3g
            org.gradle.unsafe.isolated-projects=true
            """,
        )
        write(
            "settings.gradle.kts",
            """
            pluginManagement {
                repositories {
                    google()
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositories {
                    google()
                    mavenCentral()
                }
                versionCatalogs {
                    create("libs") {
                        version("ktlintTool", "1.8.0")
                    }
                }
            }
            rootProject.name = "identified-app"
            include(":app")
            """,
        )
        write("build.gradle.kts", "")
        write(
            "app/build.gradle.kts",
            """
            plugins {
                id("sage.android.app")
            }

            android {
                namespace = "com.example.identified"
                buildTypes {
                    create("benchmark") { initWith(getByName("release")) }
                }
            }

            $sageAndroidApp
            """,
        )
        write("app/src/main/AndroidManifest.xml", "<manifest />")
        write("app/src/main/kotlin/com/example/identified/Main.kt", "package com.example.identified\n\nclass Main")
        write(".gitignore", "build/\n.gradle/\n.kotlin/\nlocal.properties")
        git("init", "-q", "-b", "main")
        commit("first", epochSeconds = 1_700_000_000)
    }

    private fun git(vararg args: String, environment: Map<String, String> = emptyMap()): String {
        val command = listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false") + args
        val process = ProcessBuilder(command).directory(dir).redirectErrorStream(true).also { it.environment() += environment }.start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.toList()} failed: $output" }
        return output.trim()
    }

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

    /** The asset in [variant]'s APK, or null when it packages none. */
    private fun packagedAsset(variant: String): String? {
        val apk = File(dir, "app/build/outputs/apk/$variant").listFiles().orEmpty().single { it.extension == "apk" }
        return ZipFile(apk).use { zip ->
            zip.getEntry("assets/build-info.properties")?.let { entry -> zip.getInputStream(entry).reader().readText() }
        }
    }

    /** The asset the debug variant's task generated, wherever AGP put it. */
    private fun generatedDebugAsset(projectDir: File = dir): String =
        File(projectDir, "app/build/generated").walk().single { it.name == "build-info.properties" }.readText()

    @Test
    fun `an app that turns it off gets no task and no asset`() {
        project(sageAndroidApp = "sageAndroidApp { buildInfoAsset = false }")

        val result = run(":app:tasks", "--all", ":app:assembleDebug")

        assertFalse("BuildInfoAsset" in result.output, result.output)
        assertNull(packagedAsset("debug"))
    }

    @Test
    fun `every variant packages the branch, full commit and commit time with nothing declared`() {
        project()

        run(":app:assemble")

        listOf("debug", "release", "benchmark").forEach { variant ->
            assertEquals("branch=main\ncommit=${head()}\ncommitTimeMs=1700000000000\n", packagedAsset(variant), variant)
        }
    }

    @Test
    fun `a new commit reuses the cached configuration and changes only what is packaged`() {
        project()
        run(":app:assembleRelease")

        commit("second", epochSeconds = 1_700_000_100)
        val second = run(":app:assembleRelease")

        assertTrue("Reusing configuration cache." in second.output, second.output)
        assertEquals("branch=main\ncommit=${head()}\ncommitTimeMs=1700000100000\n", packagedAsset("release"))
        assertEquals(TaskOutcome.SUCCESS, second.task(":app:packageRelease")?.outcome)
        listOf("compileReleaseKotlin", "minifyReleaseWithR8", "lintVitalAnalyzeRelease").forEach { task ->
            assertEquals(TaskOutcome.UP_TO_DATE, second.task(":app:$task")?.outcome, task)
        }

        // The task runs again, but the same commit gives the same bytes, so nothing is packaged again.
        val third = run(":app:assembleRelease")
        assertEquals(TaskOutcome.SUCCESS, third.task(":app:generateReleaseBuildInfoAsset")?.outcome)
        assertEquals(TaskOutcome.UP_TO_DATE, third.task(":app:packageRelease")?.outcome)
    }

    @Test
    fun `a detached head has the short commit as its branch, and a checkout without git states that the commit is unknown`() {
        project()
        git("checkout", "-q", "--detach")
        run(GENERATE_DEBUG)
        assertEquals("branch=${git("rev-parse", "--short", "HEAD")}\ncommit=${head()}\ncommitTimeMs=1700000000000\n", generatedDebugAsset())

        File(dir, ".git").deleteRecursively()
        run(GENERATE_DEBUG)
        assertEquals("branch=unknown\ncommit=unknown\n", generatedDebugAsset())
    }

    @Test
    fun `a detached worktree packages its own commit, not the main checkout's`() {
        project()
        val first = head()
        val worktree = File(Files.createTempDirectory("build-info-worktree").toFile().also { it.deleteOnExit() }, "app")
        git("worktree", "add", "-q", "--detach", worktree.absolutePath)
        File(dir, "local.properties").copyTo(File(worktree, "local.properties"))
        commit("second", epochSeconds = 1_700_000_100)

        run(GENERATE_DEBUG, projectDir = worktree)

        val asset = generatedDebugAsset(worktree)
        assertTrue("\ncommit=$first\n" in asset, asset)
        assertNotEquals(first, head())
    }

    @Test
    fun `the overrides use the app's prefixes, the environment before the Gradle property before git`() {
        project(
            """
            sageAndroidApp {
                overrideEnvironmentPrefix = "MYAPP_BUILD"
                overridePropertyPrefix = "myapp.build"
            }
            """.trimIndent().replace("\n", "\n            "),
        )

        run(
            GENERATE_DEBUG,
            "-Pmyapp.build.branch=property",
            "-Pmyapp.build.commit=feedbee",
            "-Pmyapp.build.timeMs=5",
            environment = mapOf("MYAPP_BUILD_BRANCH" to "environment"),
        )
        val overridden = generatedDebugAsset()
        assertEquals("branch=environment\ncommit=feedbee\ncommitTimeMs=5\n", overridden)

        run(GENERATE_DEBUG, "-Pmyapp.build.branch=property")
        assertEquals("branch=property\ncommit=${head()}\ncommitTimeMs=1700000000000\n", generatedDebugAsset())
        assertNotEquals(overridden, generatedDebugAsset())
    }

    private companion object {
        const val GENERATE_DEBUG = ":app:generateDebugBuildInfoAsset"

        /** This process's environment without what the versioning and the build info read. */
        val CLEAN_ENVIRONMENT: Map<String, String> = System.getenv().filterKeys {
            it !in setOf("SAGE_RELEASE", "SAGE_NIGHTLY_DATE", "GITHUB_REF_TYPE", "GITHUB_REF_NAME", "SAGE_BRANCH") &&
                !it.startsWith("SAGE_ANDROID_BUILD")
        }
    }
}
