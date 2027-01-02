import net.sigmabeta.sage.plugins.components.SageAndroidSdk
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Real builds of apps with `sage.android.app`, with the configuration cache and isolated projects on: the launcher icon
 * each variant's APK holds, read back with aapt2, for an icon in the app module and for one in a library.
 */
class SageAndroidAppDebugIconBuildTest {
    private val dir: File = Files.createTempDirectory("debug-icon").toFile().also { it.deleteOnExit() }

    private val sdk: String
        get() = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    /** An app module that depends on a library module, neither with an icon yet. */
    private fun project() {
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
            rootProject.name = "striped-app"
            include(":app", ":icons")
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
                namespace = "com.example.striped"
                buildTypes {
                    create("benchmark") { initWith(getByName("release")) }
                }
            }

            dependencies {
                implementation(project(":icons"))
            }
            """,
        )
        write(
            "icons/build.gradle.kts",
            """
            plugins {
                id("com.android.library")
            }

            android {
                namespace = "com.example.icons"
                compileSdk = 36
                defaultConfig.minSdk = 26
                buildTypes {
                    create("benchmark") { initWith(getByName("release")) }
                }
            }
            """,
        )
        write("icons/src/main/AndroidManifest.xml", "<manifest />")
        manifest("")
    }

    private fun manifest(icons: String) = write(
        "app/src/main/AndroidManifest.xml",
        """<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application $icons /></manifest>""",
    )

    /** An adaptive icon called [name] in [module], with the given background and extra layers. */
    private fun icon(module: String, name: String, background: String, extra: String = "") = write(
        "$module/src/main/res/mipmap-anydpi/$name.xml",
        """
        <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
            <background android:drawable="$background" />
            <foreground android:drawable="@drawable/ic_launcher_foreground" />
            $extra
        </adaptive-icon>
        """,
    )

    private fun vector(module: String, name: String) = write(
        "$module/src/main/res/drawable/$name.xml",
        """
        <vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp"
            android:viewportWidth="108" android:viewportHeight="108">
            <path android:fillColor="#FF006980" android:pathData="M0,0h108v108h-108z" />
        </vector>
        """,
    )

    private fun color(module: String, name: String) =
        write("$module/src/main/res/values/$name.xml", """<resources><color name="$name">#923D89</color></resources>""")

    private fun run(vararg arguments: String): BuildResult =
        GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withEnvironment(System.getenv() - VERSIONING_VARIABLES)
            .withArguments(*arguments, "--configuration-cache", "--stacktrace", *mavenMirrorArguments())
            .build()

    private fun aapt2(vararg arguments: String): String {
        val command = listOf(File(sdk, "build-tools/${SageAndroidSdk.BUILD_TOOLS}/aapt2").path) + arguments
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "$command failed: $output" }
        return output
    }

    /** The resources in one variant's APK. */
    private inner class Apk(variant: String) {
        private val file =
            File(dir, "app/build/outputs/apk/$variant").listFiles().orEmpty().single { it.extension == "apk" }.path
        private val table = aapt2("dump", "resources", file)
        private val names = Regex("""resource (0x[0-9a-f]+) (\S+)""").findAll(table)
            .associate { it.groupValues[1] to it.groupValues[2] }

        val stripeResources: List<String> get() = names.values.filter { "sage_debug" in it }

        /** The layers of the XML resource [name], each as its tag and the resource it draws. */
        fun layers(name: String): List<String> {
            val entry = table.substringAfter(" $name\n").substringBefore("resource 0x")
            val files = Regex("""\(file\) (\S+\.xml)""").findAll(entry)
            val tree = aapt2("dump", "xmltree", file, "--file", files.single().groupValues[1])
            return Regex("""E: (\S+) .*\n\s+A: \S+:drawable\(0x[0-9a-f]+\)=@(0x[0-9a-f]+)""").findAll(tree)
                .map { "${it.groupValues[1]} ${names.getValue(it.groupValues[2])}" }.toList()
        }
    }

    @Test
    fun `debug draws the stripes over the app's own background, and no other variant changes`() {
        project()
        manifest("""android:icon="@mipmap/ic_launcher" android:roundIcon="@mipmap/ic_launcher_round"""")
        listOf("background", "foreground", "monochrome").forEach { vector("app", "ic_launcher_$it") }
        listOf("ic_launcher", "ic_launcher_round").forEach {
            val monochrome = """<monochrome android:drawable="@drawable/ic_launcher_monochrome" />"""
            icon("app", it, "@drawable/ic_launcher_background", monochrome)
        }

        val result = run(":app:assemble")

        val debug = Apk("debug")
        listOf("ic_launcher", "ic_launcher_round").forEach { name ->
            assertEquals(
                listOf(
                    "background drawable/sage_debug_${name}_background",
                    "foreground drawable/ic_launcher_foreground",
                    "monochrome drawable/ic_launcher_monochrome",
                ),
                debug.layers("mipmap/$name"),
            )
            assertEquals(
                listOf("item drawable/ic_launcher_background", "item drawable/sage_debug_stripes"),
                debug.layers("drawable/sage_debug_${name}_background"),
            )
        }
        listOf("release", "benchmark").forEach { variant ->
            val apk = Apk(variant)
            assertEquals(emptyList(), apk.stripeResources, variant)
            val background = apk.layers("mipmap/ic_launcher").first()
            assertEquals("background drawable/ic_launcher_background", background, variant)
        }
        assertEquals(listOf(STRIPE_DEBUG), result.tasks.map { it.path }.filter { it.endsWith("LauncherIconStripes") })
    }

    @Test
    fun `an icon in a library is striped too, and a change to it reaches the next build`() {
        project()
        manifest("""android:icon="@mipmap/ic_launcher"""")
        vector("icons", "ic_launcher_foreground")
        color("icons", "first")
        color("icons", "second")
        icon("icons", "ic_launcher", "@color/first")

        run(":app:assembleDebug", ":app:assembleRelease")

        assertEquals(
            listOf(
                "background drawable/sage_debug_ic_launcher_background",
                "foreground drawable/ic_launcher_foreground",
            ),
            Apk("debug").layers("mipmap/ic_launcher"),
        )
        assertEquals("item color/first", Apk("debug").layers("drawable/sage_debug_ic_launcher_background").first())
        assertEquals(emptyList(), Apk("release").stripeResources)
        assertEquals("background color/first", Apk("release").layers("mipmap/ic_launcher").first())

        assertEquals(TaskOutcome.UP_TO_DATE, run(":app:assembleDebug").task(STRIPE_DEBUG)?.outcome)

        icon("icons", "ic_launcher", "@color/second")
        val changed = run(":app:assembleDebug")
        assertTrue("Reusing configuration cache." in changed.output, changed.output)
        assertEquals("item color/second", Apk("debug").layers("drawable/sage_debug_ic_launcher_background").first())
    }

    @Test
    fun `the app's icon wins over a library's of the same name, and an app without one builds unmarked`() {
        project()

        run(":app:assembleDebug")
        assertEquals(emptyList(), Apk("debug").stripeResources)

        manifest("""android:icon="@mipmap/ic_launcher"""")
        vector("app", "ic_launcher_foreground")
        color("app", "apps")
        color("icons", "librarys")
        vector("icons", "ic_launcher_foreground")
        icon("app", "ic_launcher", "@color/apps")
        icon("icons", "ic_launcher", "@color/librarys")

        run(":app:assembleDebug", ":app:lintDebug")

        assertEquals("item color/apps", Apk("debug").layers("drawable/sage_debug_ic_launcher_background").first())
        val lint = File(dir, "app/build/reports/lint-results-debug.xml").readText()
        assertFalse("sage_debug" in lint || "generated" in lint, lint)
    }

    private companion object {
        const val STRIPE_DEBUG = ":app:generateDebugLauncherIconStripes"

        /** What the versioning reads, so the test's own CI can't leak in. */
        val VERSIONING_VARIABLES =
            setOf("SAGE_RELEASE", "SAGE_NIGHTLY_DATE", "GITHUB_REF_TYPE", "GITHUB_REF_NAME", "SAGE_BRANCH")
    }
}
