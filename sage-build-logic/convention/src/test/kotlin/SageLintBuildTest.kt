import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.UnexpectedBuildSuccess
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Real lint runs of an app module that applies `sage.android.app`, with the configuration cache and isolated projects
 * on, as in an app's build.
 *
 * The app depends on an old `androidx.lifecycle:lifecycle-runtime-ktx`, whose bundled lint checks lint skips with an
 * `ObsoleteLintCustomCheck` warning: one of the third-party findings SAGE's lint configuration ignores. Under
 * `warningsAsErrors` that warning fails the build unless SAGE's configuration applies. Each test also runs a control
 * that shows the finding it relies on is really reported, so a pass is not vacuous.
 *
 * Needs the Android SDK (`sage.test.androidSdk`, which the build passes from `ANDROID_HOME`, `ANDROID_SDK_ROOT` or
 * SAGE's `local.properties`) and the google() and mavenCentral() repositories.
 */
class SageLintBuildTest {
    private val dir: File = Files.createTempDirectory("lint-build").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    private fun project() {
        val sdk = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }
        write("local.properties", "sdk.dir=$sdk")
        write(
            "gradle.properties",
            """
            warningsAsErrors=true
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
                // The conventions read versions from the app's catalog.
                versionCatalogs {
                    create("libs") {
                        version("ktlintTool", "1.8.0")
                    }
                }
            }
            rootProject.name = "lint-app"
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
                namespace = "com.example.lint"
                // The lifecycle here is old on purpose; and whether a newer one is out changes with time.
                lint.disable += "GradleDependency"
            }

            dependencies {
                implementation("$OLD_LIFECYCLE")
            }
            """,
        )
        write(
            "app/src/main/AndroidManifest.xml",
            """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application
                    android:allowBackup="false"
                    android:dataExtractionRules="@xml/data_extraction_rules"
                    android:fullBackupContent="false"
                    android:icon="@android:drawable/sym_def_app_icon"
                    android:label="Lint" />
            </manifest>
            """,
        )
        write(
            "app/src/main/res/xml/data_extraction_rules.xml",
            """
            <?xml version="1.0" encoding="utf-8"?>
            <data-extraction-rules>
                <cloud-backup>
                    <exclude domain="root" />
                </cloud-backup>
                <device-transfer>
                    <exclude domain="root" />
                </device-transfer>
            </data-extraction-rules>
            """,
        )
    }

    /** Kotlin that lint reports as `DefaultLocale`: a finding in the module's own code, for its own lint.xml to ignore. */
    private fun defaultLocaleFinding() = write(
        "app/src/main/kotlin/com/example/lint/Format.kt",
        """
        package com.example.lint

        fun format(value: Int): String = String.format("%d", value)
        """,
    )

    private fun moduleLintXml() = write(
        "app/lint.xml",
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <lint>
            <issue id="DefaultLocale">
                <ignore path="src/main/kotlin/com/example/lint/Format.kt" />
            </issue>
        </lint>
        """,
    )

    /** The app's overrides of SAGE's launch theme, which only SAGE's own themes refer to, and any [others]. */
    private fun launchThemeOverrides(vararg others: String) = write(
        "app/src/main/res/values/launch.xml",
        """
        <?xml version="1.0" encoding="utf-8"?>
        <resources>
            <color name="sage_launch_background">#FAFBFC</color>
            <item name="sage_launch_icon" type="drawable">@android:drawable/sym_def_app_icon</item>
            ${others.joinToString("") { "<color name=\"$it\">#123456</color>" }}
        </resources>
        """,
    )

    private fun runner(vararg arguments: String): GradleRunner = GradleRunner.create()
        .withProjectDir(dir)
        .withPluginClasspath()
        .withArguments(*arguments, "--configuration-cache", "--stacktrace", *mavenMirrorArguments())

    private fun lint(): BuildResult = runner(":app:lintDebug").build()

    private fun failingLint(): BuildResult = try {
        runner(":app:lintDebug").buildAndFail()
    } catch (e: UnexpectedBuildSuccess) {
        throw AssertionError(controlPassedMessage(e.buildResult), e)
    }

    /** What a control build that passed unexpectedly left behind, so its next occurrence explains itself. */
    private fun controlPassedMessage(result: BuildResult): String {
        val configs = listOf("app/lint.xml", "app/empty-lint.xml", ".gradle/sage/sage-lint.xml")
            .joinToString("\n") { path ->
                "${if (File(dir, path).isFile) "present" else "absent"}: $path"
            }
        return buildString {
            appendLine("The control lint build passed when it should have failed.")
            appendLine("Build output:")
            appendLine(result.output)
            appendLine("Lint configuration files:")
            appendLine(configs)
            appendLine("app/build.gradle.kts:")
            append(File(dir, "app/build.gradle.kts").readText())
        }
    }

    private fun BuildResult.reports(issue: String): Boolean = "[$issue]" in output

    /** What the last lint run reports as unused, such as `color.brand`. The build's output names only one error. */
    private fun unusedResources(): Set<String> =
        Regex("The resource `R\\.([^`]+)` appears to be unused")
            .findAll(File(dir, "app/build/reports/lint-results-debug.xml").readText())
            .map { it.groupValues[1] }
            .toSet()

    @Test
    fun `SAGE's ignores apply to a module without a lint xml`() {
        project()

        val result = lint()
        assertFalse(result.reports("ObsoleteLintCustomCheck"), result.output)

        // Control: with a module config of its own replacing SAGE's, the lifecycle finding fails the build.
        write("app/empty-lint.xml", "<lint />")
        File(dir, "app/build.gradle.kts").appendText("\nandroid.lint.lintConfig = file(\"empty-lint.xml\")\n")
        val control = failingLint()
        assertTrue(control.reports("ObsoleteLintCustomCheck"), control.output)
    }

    @Test
    fun `a module's lint xml applies together with SAGE's ignores`() {
        project()
        defaultLocaleFinding()

        // Control: without the module's lint.xml, its own finding fails the build, and only that one.
        val control = failingLint()
        assertTrue(control.reports("DefaultLocale"), control.output)
        assertFalse(control.reports("ObsoleteLintCustomCheck"), control.output)

        moduleLintXml()
        val result = lint()
        assertFalse(result.reports("DefaultLocale"), result.output)
        assertFalse(result.reports("ObsoleteLintCustomCheck"), result.output)
    }

    @Test
    fun `an app's launch theme overrides are not unused resources, but its other resources can be`() {
        project()
        launchThemeOverrides()

        val result = lint()
        assertFalse(result.reports("UnusedResources"), result.output)

        // Anything else unused in the same file still fails the build, a name that only starts the same way too.
        launchThemeOverrides("brand", "sage_launch_background_old")
        failingLint()
        assertEquals(setOf("color.brand", "color.sage_launch_background_old"), unusedResources())

        // Control: with a module config of its own replacing SAGE's, both overrides are reported.
        write("app/empty-lint.xml", "<lint />")
        File(dir, "app/build.gradle.kts").appendText("\nandroid.lint.lintConfig = file(\"empty-lint.xml\")\n")
        failingLint()
        assertEquals(
            setOf(
                "color.brand",
                "color.sage_launch_background_old",
                "color.sage_launch_background",
                "drawable.sage_launch_icon",
            ),
            unusedResources(),
        )
    }

    @Test
    fun `the build after a cold one reuses the configuration cache`() {
        project()

        runner(":app:help").build()
        val second = runner(":app:help").build()

        assertTrue("Reusing configuration cache." in second.output, second.output)
    }

    @Test
    fun `a reused configuration still has SAGE's lint configuration after the file is deleted`() {
        project()
        lint()
        val config = File(dir, ".gradle/sage/sage-lint.xml")
        assertTrue(config.isFile, "SAGE's lint configuration was not written to $config")

        config.delete()
        val result = lint()

        assertTrue("Reusing configuration cache." in result.output, result.output)
        assertTrue(config.isFile, "SAGE's lint configuration was not written again to $config")
        assertFalse(result.reports("ObsoleteLintCustomCheck"), result.output)
    }

    private companion object {
        /** A release whose bundled lint checks the current lint skips: pinned, since newer ones are rebuilt. */
        const val OLD_LIFECYCLE = "androidx.lifecycle:lifecycle-runtime-ktx:2.6.2"
    }
}
