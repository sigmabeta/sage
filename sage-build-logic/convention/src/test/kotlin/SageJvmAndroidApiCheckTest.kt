import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Real builds of a `sage.jvm` module, `:app`, checked by `androidApiCheck` against the real Android API signature,
 * with the configuration cache on. `:app` depends on `:lib`, a plain Kotlin/JVM module, so a call into a library on
 * the compile classpath can be told apart from a call into the platform.
 *
 * The versions come from SAGE's own catalog (`gummyBears` for the signature, `kotlin` for the standard library), so
 * the fixture checks against the signature SAGE ships. Needs the mavenCentral() repository.
 */
class SageJvmAndroidApiCheckTest {
    private val dir: File = Files.createTempDirectory("android-api-check").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    /** A version from SAGE's catalog; the test runs in `sage-build-logic/convention`. */
    private fun catalogVersion(name: String): String {
        val line = File("../../gradle/libs.versions.toml").readLines().first { it.startsWith("$name = ") }
        return line.substringAfter('"').substringBefore('"')
    }

    private fun project(appBuildExtra: String = "") {
        write(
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
                        library("kotlin-stdlib", "org.jetbrains.kotlin", "kotlin-stdlib").version("${catalogVersion("kotlin")}")
                    }
                }
            }
            rootProject.name = "api-check"
            include(":app", ":lib")
            """,
        )
        write("build.gradle.kts", "")
        write(
            "lib/build.gradle.kts",
            """
            plugins {
                id("org.jetbrains.kotlin.jvm")
            }

            // JVM 25, as sage.jvm targets, so :app can depend on it.
            java {
                sourceCompatibility = JavaVersion.VERSION_25
                targetCompatibility = JavaVersion.VERSION_25
            }
            kotlin {
                compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25
            }
            """,
        )
        // The library's own call is not the app's to answer for: only the app's classes are checked.
        write(
            "lib/src/main/kotlin/com/example/lib/TextFiles.kt",
            """
            package com.example.lib

            import java.nio.file.Files
            import java.nio.file.Path

            object TextFiles {
                fun write(path: Path, text: String): Path = Files.writeString(path, text)
            }
            """,
        )
        write(
            "app/build.gradle.kts",
            """
            plugins {
                id("sage.jvm")
            }

            dependencies {
                implementation(project(":lib"))
            }
            $appBuildExtra
            """,
        )
    }

    private fun appSource(body: String) = File(dir, "app/src/main/kotlin/com/example/app/Writer.kt").apply {
        parentFile.mkdirs()
        writeText(
            "package com.example.app\n\n" +
                "import java.nio.file.Files\nimport java.nio.file.OpenOption\nimport java.nio.file.Path\n\n" +
                body.trimIndent() + "\n",
        )
    }

    private fun runner(): GradleRunner = GradleRunner.create()
        .withProjectDir(dir)
        .withPluginClasspath()
        .withArguments(":app:androidApiCheck", "--configuration-cache", "--stacktrace", *mavenMirrorArguments())

    private fun BuildResult.outcome(path: String = ":app:androidApiCheck"): TaskOutcome? = task(path)?.outcome

    @Test
    fun `a call to Files writeString fails the check and names the call`() {
        project()
        appSource(
            """
            fun write(path: Path, text: String) {
                Files.writeString(path, text)
            }
            """,
        )

        val result = runner().buildAndFail()

        assertEquals(TaskOutcome.FAILED, result.outcome(), result.output)
        assertTrue("call(s) to an API Android lacks at min SDK 26" in result.output, result.output)
        assertTrue(
            "com/example/app/WriterKt.class:8: Undefined reference: java.nio.file.Path " +
                "java.nio.file.Files.writeString(java.nio.file.Path, CharSequence, java.nio.file.OpenOption[])" in result.output,
            result.output,
        )
    }

    @Test
    fun `the same text written as bytes passes`() {
        project()
        appSource(
            """
            fun write(path: Path, text: String) {
                Files.write(path, text.toByteArray(Charsets.UTF_8))
            }
            """,
        )

        assertEquals(TaskOutcome.SUCCESS, runner().build().outcome())
    }

    @Test
    fun `an opted-out module skips the check and compiles nothing for it`() {
        project(appBuildExtra = "sageJvm { androidApiCheck = false }")
        appSource(
            """
            fun write(path: Path, text: String) {
                Files.writeString(path, text)
            }
            """,
        )

        val result = runner().build()

        assertEquals(TaskOutcome.SKIPPED, result.outcome(), result.output)
        assertNull(result.task(":app:compileKotlin"), result.output)
        assertNull(result.task(":lib:compileKotlin"), result.output)
    }

    @Test
    fun `a call into a library on the compile classpath passes`() {
        project()
        appSource(
            """
            fun write(path: Path, text: String) {
                com.example.lib.TextFiles.write(path, text)
            }
            """,
        )

        assertEquals(TaskOutcome.SUCCESS, runner().build().outcome())
    }

    // References passed as values. Kotlin compiles each one below to a plain call of the platform method: a vararg
    // reference (`Files::writeString`) through a synthetic adapter class, a function-type reference through a
    // synthetic class, and a SAM conversion through invokedynamic whose handle is a synthetic bridge in the module.
    // Only javac puts the platform method itself in the bootstrap MethodHandle; animal-sniffer reads that too.

    @Test
    fun `a Kotlin SAM reference to Files writeString is caught`() {
        project()
        appSource(
            """
            fun interface TextWriter {
                fun write(path: Path, text: CharSequence, vararg options: OpenOption): Path
            }

            fun writer(): TextWriter = TextWriter(Files::writeString)
            """,
        )

        assertCaught("java.nio.file.Files.writeString(java.nio.file.Path, CharSequence, java.nio.file.OpenOption[])")
    }

    @Test
    fun `a Kotlin function-type reference to Files writeString is caught`() {
        project()
        appSource(
            """
            fun writer(): (Path, CharSequence, Array<out OpenOption>) -> Path = Files::writeString
            """,
        )

        assertCaught("java.nio.file.Files.writeString(java.nio.file.Path, CharSequence, java.nio.file.OpenOption[])")
    }

    @Test
    fun `a Kotlin SAM reference compiled to invokedynamic is caught`() {
        project()
        appSource(
            """
            fun pathOf(): java.util.function.Function<java.net.URI, Path> = java.util.function.Function(Path::of)
            """,
        )

        assertCaught("java.nio.file.Path.of(java.net.URI)")
    }

    @Test
    fun `a Java method reference whose invokedynamic handle is the platform method is caught`() {
        project()
        appSource("fun unused() = Unit")
        File(dir, "app/src/main/java/com/example/app/JavaRef.java").apply { parentFile.mkdirs() }.writeText(
            """
            package com.example.app;

            import java.net.URI;
            import java.nio.file.Path;
            import java.util.function.Function;

            public final class JavaRef {
                public static Function<URI, Path> pathOf() {
                    return Path::of;
                }
            }
            """.trimIndent() + "\n",
        )

        assertCaught("com/example/app/JavaRef.class:9: Undefined reference: java.nio.file.Path java.nio.file.Path.of(java.net.URI)")
    }

    private fun assertCaught(expected: String) {
        val result = runner().buildAndFail()
        assertEquals(TaskOutcome.FAILED, result.outcome(), result.output)
        assertTrue(expected in result.output, result.output)
    }
}
