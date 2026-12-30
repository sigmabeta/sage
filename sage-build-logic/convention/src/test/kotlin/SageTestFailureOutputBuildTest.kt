import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Real builds of a `sage.jvm` module with one test class: a failed `assertEquals` is logged with its message
 * and the test's own stack frame, while a passing test adds no lines.
 */
class SageTestFailureOutputBuildTest {
    private fun write(dir: File, path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    /** A version from SAGE's catalog; the test runs in `sage-build-logic/convention`. */
    private fun catalogVersion(name: String): String {
        val line = File("../../gradle/libs.versions.toml").readLines().first { it.startsWith("$name = ") }
        return line.substringAfter('"').substringBefore('"')
    }

    private fun fixture(testSource: String): File {
        val dir = Files.createTempDirectory("test-failure-output").toFile().also { it.deleteOnExit() }
        write(
            dir,
            "settings.gradle.kts",
            """
            pluginManagement {
                repositories {
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositories {
                    mavenCentral()
                }
                versionCatalogs {
                    create("libs") {
                        version("ktlintTool", "${catalogVersion("ktlintTool")}")
                        version("gummyBears", "${catalogVersion("gummyBears")}")
                        library("kotlin-stdlib", "org.jetbrains.kotlin", "kotlin-stdlib")
                            .version("${catalogVersion("kotlin")}")
                    }
                }
            }
            rootProject.name = "test-failure-output"
            include(":app")
            """,
        )
        write(dir, "build.gradle.kts", "")
        write(
            dir,
            "app/build.gradle.kts",
            """
            plugins {
                id("sage.jvm")
            }

            dependencies {
                testImplementation("org.jetbrains.kotlin:kotlin-test-junit:${catalogVersion("kotlin")}")
            }
            """,
        )
        write(dir, "app/src/test/kotlin/com/example/SampleTest.kt", testSource)
        return dir
    }

    private fun runner(dir: File, vararg arguments: String): GradleRunner = GradleRunner.create()
        .withProjectDir(dir)
        .withPluginClasspath()
        .withArguments(*arguments, "--configuration-cache", *mavenMirrorArguments())

    @Test
    fun `a failed assertEquals prints its expected and actual values`() {
        val dir = fixture(
            """
            package com.example

            import kotlin.test.Test
            import kotlin.test.assertEquals

            class SampleTest {
                @Test
                fun fails() {
                    assertEquals(1, 2)
                }
            }
            """,
        )

        val result = runner(dir, ":app:test").buildAndFail()

        assertEquals(TaskOutcome.FAILED, result.task(":app:test")?.outcome, result.output)
        assertTrue("expected:<1> but was:<2>" in result.output, result.output)
        assertTrue("com.example.SampleTest.fails(SampleTest.kt:" in result.output, result.output)
        assertFalse("org.gradle." in result.output, result.output)
        assertFalse("org.junit.runners" in result.output, result.output)
        assertFalse("java.lang.reflect.Method.invoke" in result.output, result.output)
    }

    @Test
    fun `a passing test prints nothing`() {
        val dir = fixture(
            """
            package com.example

            import kotlin.test.Test
            import kotlin.test.assertEquals

            class SampleTest {
                @Test
                fun passes() {
                    assertEquals(2, 1 + 1)
                }
            }
            """,
        )

        val result = runner(dir, ":app:test").build()

        assertEquals(TaskOutcome.SUCCESS, result.task(":app:test")?.outcome, result.output)
        assertFalse("SampleTest" in result.output, result.output)
        assertFalse("PASSED" in result.output, result.output)
    }
}
