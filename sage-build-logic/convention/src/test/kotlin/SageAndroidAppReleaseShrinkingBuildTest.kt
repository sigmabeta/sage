import net.sigmabeta.sage.plugins.components.SageAndroidSdk
import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A real R8 build of an app module that declares nothing about minification, with the configuration cache and isolated
 * projects on: SAGE's shared rules and the module's own reach R8 in `release` and in a `benchmark` made from it.
 *
 * Removing any one shared rule fails a test here. A rule is checked by what it does to the mapping or the dex, except
 * the attributes whose loss shows in neither: R8 keeps line numbers for this minSdk anyway, and AGP's defaults repeat
 * `InnerClasses` and `EnclosingMethod`. Those are looked up in SAGE's own section of the configuration R8 merged.
 */
class SageAndroidAppReleaseShrinkingBuildTest {
    private val dir: File = Files.createTempDirectory("release-shrinking-build").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    private val sdk: String
        get() = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }

    /**
     * An app module with [appRules] as its `proguard-rules.pro`. Its Activity hands [shows] to the platform, so R8 can't
     * remove those objects.
     */
    private fun project(shows: String = "null", appRules: String = ORDINARY_RULE) {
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
            rootProject.name = "shrunk-app"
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
                namespace = "com.example.shrunk"
                buildTypes {
                    create("benchmark") { initWith(getByName("release")) }
                }
            }
            """,
        )
        write("app/proguard-rules.pro", appRules)
        write(
            "app/src/main/AndroidManifest.xml",
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application>
                    <activity android:name=".MainActivity" android:exported="false" />
                </application>
            </manifest>
            """,
        )
        write(
            "app/src/main/kotlin/com/example/shrunk/MainActivity.kt",
            """
            package com.example.shrunk

            import android.app.Activity
            import android.os.Bundle

            class MainActivity : Activity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    window.decorView.tag = $shows
                    if (intent.action == null) throw ReachableException("no action")
                }
            }

            class ReachableException(message: String) : RuntimeException(message)

            class Ordinary
            """,
        )
    }

    /** A stand-in for Voyager's `Screen`, and a `HomeScreen` that implements it. */
    private fun voyagerScreen() {
        write(
            "app/src/main/kotlin/cafe/adriel/voyager/core/screen/Screen.kt",
            """
            package cafe.adriel.voyager.core.screen

            interface Screen : java.io.Serializable
            """,
        )
        write(
            "app/src/main/kotlin/com/example/shrunk/HomeScreen.kt",
            """
            package com.example.shrunk

            class HomeScreen : cafe.adriel.voyager.core.screen.Screen
            """,
        )
    }

    /** Runs R8 on [variants] and checks that it had nothing to say about the shared rules. */
    private fun minify(vararg variants: String) {
        val tasks = variants.map { ":app:minify${it.replaceFirstChar(Char::uppercaseChar)}WithR8" }
        val output = GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withEnvironment(System.getenv() - VERSIONING_VARIABLES)
            .withArguments(tasks + listOf("--configuration-cache", "--stacktrace", *mavenMirrorArguments()))
            .build()
            .output
        listOf("voyager", "warning:", "missing class").forEach { complaint ->
            assertFalse(output.contains(complaint, ignoreCase = true), output)
        }
    }

    /** What R8 called [className] in [variant]'s mapping, or null when the mapping doesn't have it. */
    private fun mappedName(variant: String, className: String): String? =
        File(dir, "app/build/outputs/mapping/$variant/mapping.txt").readLines()
            .firstOrNull { it.startsWith("$className -> ") }
            ?.substringAfter(" -> ")
            ?.removeSuffix(":")

    /** The attributes SAGE's own rules file keeps, from its section of the configuration R8 merged for [variant]. */
    private fun attributesSageKeeps(variant: String): Set<String> =
        File(dir, "app/build/outputs/mapping/$variant/configuration.txt").readLines()
            .dropWhile { !(it.startsWith("# The proguard configuration file for") && it.endsWith("/$SHARED_RULES")) }
            .takeWhile { !it.startsWith("# End of content from") }
            .filter { it.startsWith("-keepattributes ") }
            .flatMap { it.removePrefix("-keepattributes ").split(",") }
            .toSet()

    /** The bytes of [variant]'s dex files as text, in which their ASCII strings can be searched for. */
    private fun dexText(variant: String): String =
        File(dir, "app/build/intermediates/dex/$variant").walk().filter { it.extension == "dex" }
            .joinToString("") { it.readText(Charsets.ISO_8859_1) }

    /**
     * The nested classes in [variant]'s dex, each with the outer class and the simple name recorded for it. Without that
     * record `simpleName` is everything after the package: `MyScreen$Home` and not `Home`.
     */
    private fun nestedClasses(variant: String): Map<String, Pair<String, String>> {
        val dexFiles = File(dir, "app/build/intermediates/dex/$variant").walk().filter { it.extension == "dex" }.map { it.path }
        val dexdump = File(sdk, "build-tools/${SageAndroidSdk.BUILD_TOOLS}/dexdump").path
        val process = ProcessBuilder(listOf(dexdump, "-a") + dexFiles).redirectErrorStream(true).start()
        val dump = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "dexdump failed: $dump" }
        // dexdump prints a class's annotations just before its descriptor.
        return Regex("""EnclosingClass; value=L(\S+);\n.*InnerClass; .*name="(\w+)"\n(?:.*\n){0,9}?  Class descriptor  : 'L(\S+);'""")
            .findAll(dump)
            .associate { match ->
                val (outer, simpleName, nested) = match.destructured
                nested.replace('/', '.') to (outer.replace('/', '.') to simpleName)
            }
    }

    @Test
    fun `every shared rule reaches R8 in release and in a benchmark made from it, and an ordinary class is renamed`() {
        project(shows = "HomeScreen()")
        voyagerScreen()

        minify("release", "benchmark")

        listOf("release", "benchmark").forEach { variant ->
            assertEquals(EXCEPTION, mappedName(variant, EXCEPTION), variant)
            assertEquals(SCREEN, mappedName(variant, SCREEN), variant)
            assertNotEquals(ORDINARY, assertNotNull(mappedName(variant, ORDINARY), variant), variant)
            assertEquals(
                setOf("SourceFile", "LineNumberTable", "InnerClasses", "EnclosingMethod"),
                attributesSageKeeps(variant),
                variant,
            )
            // R8 writes its own map id as every class's source file, unless it keeps the attribute and is told a name.
            val dex = dexText(variant)
            assertTrue("SourceFile" in dex, "$variant: no class has SourceFile as its source file")
            assertFalse("r8-map-id-" in dex, "$variant: the source file is R8's map id")
        }
    }

    @Test
    fun `an app without Voyager builds without a complaint about the rule for its screens`() {
        project()

        minify("release")

        assertEquals(EXCEPTION, mappedName("release", EXCEPTION))
    }

    @Test
    fun `the rules Telemetry's README gives for a nested route key keep its simple name`() {
        project(shows = "if (intent.flags == 0) MyScreen.Home else MyScreen.Detail(1)", appRules = ROUTE_KEY_RULES)
        write(
            "app/src/main/kotlin/com/example/shrunk/MyScreen.kt",
            """
            package com.example.shrunk

            sealed interface MyScreen {
                data object Home : MyScreen
                data class Detail(val id: Long) : MyScreen
            }
            """,
        )

        minify("release")

        val nested = nestedClasses("release")
        assertEquals(ROUTE_KEY to "Home", nested["$ROUTE_KEY\$Home"], nested.toString())
        assertEquals(ROUTE_KEY to "Detail", nested["$ROUTE_KEY\$Detail"], nested.toString())
    }

    private companion object {
        /** What the versioning reads, so the test's own CI can't leak in. */
        val VERSIONING_VARIABLES =
            setOf("SAGE_RELEASE", "SAGE_NIGHTLY_DATE", "GITHUB_REF_TYPE", "GITHUB_REF_NAME", "SAGE_BRANCH")

        /** Nothing uses `Ordinary`, so it is in the mapping only if R8 read the module's own rules. */
        const val ORDINARY_RULE = "-keep,allowobfuscation class com.example.shrunk.Ordinary"

        /** The rules in "Class names in a minified app" of `common/telemetry/README.md`, for this app's package. */
        val ROUTE_KEY_RULES = """
            -keepnames class com.example.shrunk.**
            -keep class com.example.shrunk.MyScreen
            -keep class com.example.shrunk.MyScreen$*
        """.trimIndent()

        const val ROUTE_KEY = "com.example.shrunk.MyScreen"
        const val SHARED_RULES = "sage-android-app-rules.pro"
        const val EXCEPTION = "com.example.shrunk.ReachableException"
        const val SCREEN = "com.example.shrunk.HomeScreen"
        const val ORDINARY = "com.example.shrunk.Ordinary"
    }
}
