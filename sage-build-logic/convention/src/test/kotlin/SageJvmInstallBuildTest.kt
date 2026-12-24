import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import java.util.jar.JarFile
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Real builds of a `sage.jvm` program that installs with the `application` plugin and has Compose's runtime on its
 * class path, with the configuration cache on. Compose's own `runtime-desktop` jar holds no classes: it depends on
 * AndroidX's, whose jar has the same file name. The program calls into it, so a run of the installed start script
 * needs the real one. Needs the google() and mavenCentral() repositories.
 */
class SageJvmInstallBuildTest {
    private val dir: File = Files.createTempDirectory("jvm-install").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    /** A version from SAGE's catalog; the test runs in `sage-build-logic/convention`. */
    private fun catalogVersion(name: String): String {
        val line = File("../../gradle/libs.versions.toml").readLines().first { it.startsWith("$name = ") }
        return line.substringAfter('"').substringBefore('"')
    }

    private val compose = catalogVersion("composeMultiplatform")

    private fun project(buildExtra: String = "") {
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
                    google()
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
            rootProject.name = "install"
            include(":program")
            """,
        )
        write(
            "program/build.gradle.kts",
            """
            plugins {
                id("sage.jvm")
                application
            }

            application {
                mainClass = "com.example.MainKt"
            }

            dependencies {
                implementation("org.jetbrains.compose.runtime:runtime:$compose")
            }

            $buildExtra
            """,
        )
        write(
            "program/src/main/kotlin/com/example/Main.kt",
            """
            package com.example

            import androidx.compose.runtime.mutableStateOf

            fun main() {
                println("state=" + mutableStateOf(42).value)
            }
            """,
        )
    }

    private fun run(vararg arguments: String): BuildResult =
        GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withArguments(*arguments, "--configuration-cache", "--stacktrace", *mavenMirrorArguments())
            .build()

    private val install: File get() = File(dir, "program/build/install/program")

    private val realJar get() = "androidx.compose.runtime-runtime-desktop-$compose.jar"
    private val emptyJar get() = "org.jetbrains.compose.runtime-runtime-desktop-$compose.jar"

    private fun installedJars(): Set<String> = File(install, "lib").list().orEmpty().toSet()

    /** The jars the start script puts on the class path. */
    private fun startScriptJars(): List<String> =
        File(install, "bin/program").readLines().single { it.startsWith("CLASSPATH=") }
            .substringAfter('=').trim('"').split(':').map { it.substringAfterLast('/') }

    private fun startInstalled(): String {
        val process = ProcessBuilder(File(install, "bin/program").path).redirectErrorStream(true)
        process.environment()["JAVA_HOME"] = System.getProperty("java.home")
        return process.start().let { started ->
            val output = started.inputStream.bufferedReader().readText()
            check(started.waitFor() == 0) { "The installed program failed: $output" }
            output.trim()
        }
    }

    private fun assertInstalledWithTheRealClasses() {
        val jars = installedJars()
        assertTrue(realJar in jars && emptyJar in jars, jars.toString())
        JarFile(File(install, "lib/$realJar")).use {
            assertTrue(it.getEntry("androidx/compose/runtime/SnapshotStateKt.class") != null, "$realJar has no Compose classes")
        }
        assertEquals(jars, startScriptJars().toSet(), "the start script and lib/ must name the same jars")
        assertEquals(jars.size, startScriptJars().size, "the start script names a jar twice")
        assertEquals("state=42", startInstalled())
    }

    @Test
    fun `jars with the same name are all installed, under names the start script uses`() {
        project()

        run("installDist")

        assertInstalledWithTheRealClasses()
        val jars = installedJars()
        assertTrue("program.jar" in jars, jars.toString())
        assertTrue(
            "kotlin-stdlib-${catalogVersion("kotlin")}.jar" in jars,
            "a jar whose name is its own keeps it: $jars",
        )
        assertTrue("Reusing configuration cache." in run("installDist").output)
    }

    @Test
    fun `the zip and the tar hold the same jars as the install`() {
        project()

        run("installDist", "distZip", "distTar")

        val expected = installedJars()
        val zipped = ZipFile(File(dir, "program/build/distributions/program.zip")).use { zip ->
            zip.entries().asSequence().map { it.name }.filter { it.startsWith("program/lib/") && it.endsWith(".jar") }.toList()
        }
        assertEquals(expected.sorted(), zipped.map { it.substringAfterLast('/') }.sorted())
        val tar = ProcessBuilder("tar", "-tf", File(dir, "program/build/distributions/program.tar").path).start()
        val tarred = tar.inputStream.bufferedReader().readLines().filter { it.startsWith("program/lib/") && it.endsWith(".jar") }
        assertEquals(expected.sorted(), tarred.map { it.substringAfterLast('/') }.sorted())
    }

    @Test
    fun `an app that excludes duplicates still installs the real classes`() {
        project("""tasks.named<AbstractCopyTask>("installDist") { duplicatesStrategy = DuplicatesStrategy.EXCLUDE }""")

        run("installDist")

        assertInstalledWithTheRealClasses()
    }
}
