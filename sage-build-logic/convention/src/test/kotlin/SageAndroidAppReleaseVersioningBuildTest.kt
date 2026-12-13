import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersioning
import net.sigmabeta.sage.plugins.versioning.VersionInputs
import net.sigmabeta.sage.plugins.versioning.calculateVersionCode
import net.sigmabeta.sage.plugins.versioning.releaseOnTagMessage
import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Real builds of an app module: by default every variant builds as the synthetic `0.0.0-dev` (1), with or without a
 * tag; the release switch (`SAGE_RELEASE` / `sage.versioning.release`) versions the release from the tag HEAD is on,
 * and fails it otherwise; the nightly switch (`SAGE_NIGHTLY_DATE`) versions it by the date as a separate app; and in a
 * dev build, a release build on a tag (`GITHUB_REF_TYPE=tag`) fails.
 *
 * [SageAndroidAppVersioningWiringTest] covers the variants' versions in more checkouts and an app's own
 * `appVersioning { }` block.
 */
class SageAndroidAppReleaseVersioningBuildTest {
    private val dir: File = Files.createTempDirectory("release-versioning-build").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    /** An app module in a repository with one commit, tagged [tag] when given. */
    private fun project(tag: String? = null) {
        val sdk = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }
        write("local.properties", "sdk.dir=$sdk")
        write(
            "gradle.properties",
            """
            android.useAndroidX=true
            org.gradle.jvmargs=-Xmx3g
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
            rootProject.name = "versioned-app"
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
                namespace = "com.example.versioned"
            }
            """,
        )
        write("app/src/main/AndroidManifest.xml", "<manifest />")
        write(".gitignore", "build/\n.gradle/\nlocal.properties")
        git("init", "-q")
        git("add", "-A")
        git("commit", "-q", "-m", "first")
        if (tag != null) git("tag", tag)
    }

    private fun git(vararg args: String) {
        val command = listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false") + args
        val process = ProcessBuilder(command).directory(dir).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.toList()} failed: $output" }
    }

    /**
     * A runner with the test's environment, minus the variables the versioning reads (so the test's own CI can't leak
     * in), plus [env].
     */
    private fun runner(env: Map<String, String>, vararg arguments: String): GradleRunner =
        GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withEnvironment(System.getenv() - READ_VARIABLES + env)
            .withArguments(*arguments, "--stacktrace", *mavenMirrorArguments())

    /** The applicationId in [variant]'s APK metadata. */
    private fun apkApplicationId(variant: String): String {
        val metadata = File(dir, "app/build/outputs/apk/$variant/output-metadata.json").readText()
        return checkNotNull(Regex("\"applicationId\"\\s*:\\s*\"([^\"]*)\"").find(metadata)?.groupValues?.get(1)) { metadata }
    }

    /** The version code and name in [variant]'s APK metadata. */
    private fun apkVersion(variant: String): Pair<Int, String> {
        val metadata = File(dir, "app/build/outputs/apk/$variant/output-metadata.json").readText()
        val code = Regex("\"versionCode\"\\s*:\\s*(\\d+)").find(metadata)?.groupValues?.get(1)
        val name = Regex("\"versionName\"\\s*:\\s*\"([^\"]*)\"").find(metadata)?.groupValues?.get(1)
        return checkNotNull(code) { metadata }.toInt() to checkNotNull(name) { metadata }
    }

    @Test
    fun `by default a tag-less release and debug build as 0_0_0-dev, and the APKs are collected under that name`() {
        project()

        runner(emptyMap(), ":app:assembleRelease", ":app:assembleDebug", ":app:collectReleaseApks").build()

        assertEquals(1 to "0.0.0-dev", apkVersion("release"))
        assertEquals(1 to "0.0.0-dev", apkVersion("debug"))
        val collected = File(dir, "app/build/outputs/release-apks").list().orEmpty().toSet()
        assertTrue("versioned-app-0.0.0-dev-universal.apk" in collected, collected.toString())
    }

    @Test
    fun `the environment variable versions the release from git, on a tag, and leaves debug synthetic`() {
        project(tag = "1.2.0")

        runner(mapOf("SAGE_RELEASE" to "true", "GITHUB_REF_TYPE" to "tag"), ":app:assembleRelease", ":app:assembleDebug").build()

        val code = calculateVersionCode(AppVersioning.standardLayout(AppPlatform.Android), VersionInputs("1.2.0", 0, env = { null })).value
        assertEquals(code to "1.2.0", apkVersion("release"))
        assertEquals(1 to "0.0.0-dev", apkVersion("debug"))
    }

    @Test
    fun `a release past its tag fails`() {
        project(tag = "1.2.0")
        File(dir, "app/history.txt").writeText("after")
        git("add", "-A")
        git("commit", "-q", "-m", "after the tag")

        val failed = runner(mapOf("SAGE_RELEASE" to "true"), ":app:assembleRelease").buildAndFail()

        assertTrue("1 commit(s) after tag '1.2.0'" in failed.output, failed.output)
    }

    @Test
    fun `a nightly builds the release as a separate app versioned by its date, and debug as it was`() {
        project(tag = "1.2.0")
        git("tag", "nightly")
        val nightly = mapOf("SAGE_NIGHTLY_DATE" to "261210", "GITHUB_REF_TYPE" to "tag")

        runner(nightly, ":app:assembleRelease", ":app:assembleDebug", ":app:collectReleaseApks").build()

        assertEquals(2612101 to "261210", apkVersion("release"))
        assertEquals("com.example.versioned.nightly", apkApplicationId("release"))
        assertEquals(1 to "0.0.0-dev", apkVersion("debug"))
        assertEquals("com.example.versioned", apkApplicationId("debug"))
        val collected = File(dir, "app/build/outputs/release-apks").list().orEmpty().toSet()
        assertTrue("versioned-app-nightly-261210-universal.apk" in collected, collected.toString())
    }

    @Test
    fun `the Gradle property versions the release from git`() {
        project(tag = "1.2.0")

        runner(emptyMap(), ":app:assembleRelease", "-Psage.versioning.release=true").build()

        assertEquals("1.2.0", apkVersion("release").second)
    }

    @Test
    fun `with the release switch a tag-less release still fails, and a value other than true is off`() {
        project()

        val failed = runner(emptyMap(), ":app:assembleRelease", "-Psage.versioning.release=true").buildAndFail()
        assertTrue("no git tag is reachable from HEAD" in failed.output, failed.output)

        runner(mapOf("SAGE_RELEASE" to "1"), ":app:assembleRelease").build()
        assertEquals(1 to "0.0.0-dev", apkVersion("release"))
    }

    @Test
    fun `on a tag without the switch a release build fails and a debug build doesn't`() {
        project(tag = "1.2.0")
        val onTag = mapOf("GITHUB_REF_TYPE" to "tag")

        runner(onTag, ":app:assembleDebug").build()

        val failed = runner(onTag, ":app:assembleRelease").buildAndFail()
        assertTrue(releaseOnTagMessage("release") in failed.output, failed.output)
    }

    @Test
    fun `the tag guard reads the ref type when it runs, so a reused configuration cache still fails on a tag`() {
        project(tag = "1.2.0")

        val first = runner(emptyMap(), ":app:assembleRelease", "--configuration-cache").build()
        assertTrue("Configuration cache entry stored." in first.output, first.output)

        val second = runner(mapOf("GITHUB_REF_TYPE" to "tag"), ":app:assembleRelease", "--configuration-cache").buildAndFail()
        assertTrue("Reusing configuration cache." in second.output, second.output)
        assertTrue(releaseOnTagMessage("release") in second.output, second.output)
    }

    private companion object {
        val READ_VARIABLES = setOf("SAGE_RELEASE", "SAGE_NIGHTLY_DATE", "GITHUB_REF_TYPE", "GITHUB_REF_NAME", "SAGE_BRANCH")
    }
}
