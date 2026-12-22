import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Real builds of a desktop app module that turns on `sageDesktopApp { telemetryEndpoint }`, with the configuration cache
 * on: the generated object the app compiles, and where else the write token ends up.
 */
class SageDesktopAppTelemetryEndpointBuildTest {
    private val build = TelemetryTestBuild("telemetry-object")

    private fun project(
        kotlinPlugin: String = "org.jetbrains.kotlin.jvm",
        sources: String = "src/main/kotlin",
        telemetryEndpoint: String = "telemetryEndpoint = true",
        kotlin: String = "",
    ) {
        build.writeSettings(
            """
            dependencyResolutionManagement { repositories { mavenCentral() } }
            rootProject.name = "app"
            """,
        )
        build.write("gradle.properties", "org.gradle.jvmargs=-Xmx1536m\nkotlin.compiler.execution.strategy=in-process")
        build.write(
            "build.gradle.kts",
            """
            plugins {
                id("$kotlinPlugin")
                id("sage.desktop.app")
            }

            $kotlin

            sageDesktopApp {
                buildInfoPackage.set("com.example.desktop")
                $telemetryEndpoint
            }
            """,
        )
        if (telemetryEndpoint.isNotEmpty()) {
            build.write(
                "$sources/Main.kt",
                """
                package com.example.desktop

                fun main() = println(TelemetryBuildConfig.URL + TelemetryBuildConfig.TOKEN)
                """,
            )
        }
    }

    private val generated: File
        get() = File(build.dir, "build/generated/telemetryConfig/com/example/desktop/TelemetryBuildConfig.kt")

    private fun assertGenerated(url: String, token: String) {
        val source = generated.readText()
        assertTrue("    val URL: String = \"$url\"\n" in source, source)
        assertTrue("    val TOKEN: String = \"$token\"\n" in source, source)
    }

    @Test
    fun `an app that does not turn it on gets no task and no object`() {
        project(telemetryEndpoint = "")

        val result = build.run("tasks", "--all", "classes", environment = BOTH_VARIABLES)

        assertFalse("TelemetryConfig" in result.output, result.output)
        assertFalse(generated.exists())
    }

    @Test
    fun `the app compiles against the endpoint it was given, and the token stays out of the build cache`() {
        project()

        build.run("classes", environment = BOTH_VARIABLES)
        assertGenerated(TEST_ENDPOINT, TEST_TOKEN)
        // The second build takes the configuration from the cache, where the guard must hold too.
        val rotated = build.run("classes", "--info", environment = BOTH_VARIABLES + (TELEMETRY_TOKEN_VARIABLE to ROTATED_TOKEN))

        assertGenerated(TEST_ENDPOINT, ROTATED_TOKEN)
        assertTrue("Reusing configuration cache." in rotated.output, rotated.output)
        listOf(TEST_TOKEN, ROTATED_TOKEN).forEach { token ->
            assertEquals(emptyList(), build.buildCacheEntriesWith(token))
            assertEquals(emptyList(), build.gradleStateWith(token))
            assertFalse(token in rotated.output, "the token is in the build's output")
        }
    }

    @Test
    fun `without the variables the endpoint is blank, Gradle properties included, and the compile is cached as usual`() {
        project()

        build.run(
            "classes",
            "-P$TELEMETRY_URL_VARIABLE=$TEST_ENDPOINT",
            "-P$TELEMETRY_TOKEN_VARIABLE=$TEST_TOKEN",
            "-Psage.telemetry.build.url=$TEST_ENDPOINT",
            "-Psage.telemetry.build.token=$TEST_TOKEN",
        )
        assertGenerated("", "")

        File(build.dir, "build").deleteRecursively()
        assertEquals(TaskOutcome.FROM_CACHE, build.run("classes").task(":compileKotlin")?.outcome)
    }

    @Test
    fun `only one of the two variables fails the build, naming both and showing neither value`() {
        project()

        mapOf(TELEMETRY_URL_VARIABLE to TELEMETRY_TOKEN_VARIABLE, TELEMETRY_TOKEN_VARIABLE to TELEMETRY_URL_VARIABLE).forEach { (set, missing) ->
            val failed = build.fail(GENERATE, environment = mapOf(set to BOTH_VARIABLES.getValue(set), missing to " "))

            assertTrue("$set is set but $missing is not" in failed.output, failed.output)
            assertFalse(TEST_TOKEN in failed.output || TEST_ENDPOINT in failed.output, "a value is in the build's output")
        }
    }

    @Test
    fun `a Multiplatform app gets the object in jvmMain`() {
        project(kotlinPlugin = "org.jetbrains.kotlin.multiplatform", sources = "src/jvmMain/kotlin", kotlin = "kotlin { jvm() }")

        build.run("jvmMainClasses", environment = BOTH_VARIABLES)

        assertGenerated(TEST_ENDPOINT, TEST_TOKEN)
        assertEquals(emptyList(), build.buildCacheEntriesWith(TEST_TOKEN))
    }

    private companion object {
        const val GENERATE = "generateTelemetryConfig"
        const val ROTATED_TOKEN = "wt-rotated-canary-89"
    }
}
