import net.sigmabeta.sage.plugins.desktop.PackageOs
import net.sigmabeta.sage.plugins.desktop.hostPackageOs
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Real runs and app images of a small desktop app with a splash image, with the configuration cache and isolated
 * projects on. The app is Java without dependencies, so the builds fetch little and compile no Kotlin. It runs
 * headless, so Java gets the splash argument and shows nothing.
 */
class SageDesktopAppSplashBuildTest {
    private val dir: File =
        Files.createTempDirectory("desktop-splash-build").toFile().canonicalFile.also { it.deleteOnExit() }
    private val image = File(dir, "src/main/splash/splash.png")

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    private fun project() {
        write("settings.gradle.kts", """rootProject.name = "app"""")
        write(
            "gradle.properties",
            """
            kotlin.stdlib.default.dependency=false
            org.gradle.unsafe.isolated-projects=true
            """,
        )
        write(
            "build.gradle.kts",
            """
            plugins {
                id("org.jetbrains.kotlin.jvm")
                id("org.jetbrains.kotlin.plugin.compose")
                id("org.jetbrains.compose")
                id("sage.desktop.app")
            }

            repositories { mavenCentral() }

            // Nothing here is Kotlin but the generated build info, which would need the standard library.
            tasks.compileKotlin { enabled = false }

            sageDesktopApp { buildInfoPackage.set("com.example.desktop") }

            compose.desktop.application {
                mainClass = "com.example.desktop.Main"
                jvmArgs("-Djava.awt.headless=true")
                nativeDistributions {
                    targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.Rpm)
                    packageName = "demo"
                    modules = arrayListOf("java.base")
                    appResourcesRootDir.set(layout.projectDirectory.dir("staged"))
                }
            }
            """,
        )
        write("staged/common/library.txt", "the app's own")
        write(
            "src/main/java/com/example/desktop/Main.java",
            """
            package com.example.desktop;

            public class Main {
                public static void main(String[] args) {
                    for (String argument : ProcessHandle.current().info().arguments().orElseThrow()) {
                        if (argument.startsWith("-splash:") || argument.startsWith("-Djava.awt")) {
                            System.out.println("argument=" + argument);
                        }
                    }
                }
            }
            """,
        )
    }

    private fun addImage() {
        image.parentFile.mkdirs()
        image.writeText("image")
    }

    private fun runner(vararg arguments: String): GradleRunner = GradleRunner.create()
        .withProjectDir(dir)
        .withPluginClasspath()
        .withArguments(*arguments, "--configuration-cache", "--stacktrace", *mavenMirrorArguments())

    private fun build(vararg arguments: String): BuildResult = runner(*arguments).build()

    /** The JVM arguments the app printed, of those it looks for. */
    private fun BuildResult.arguments(): List<String> =
        output.lines().filter { it.startsWith("argument=") }.map { it.substringAfter('=') }

    /** The one file named [name] under [root], a path in the build folder. */
    private fun only(root: String, name: String): File =
        File(dir, "build/compose/$root").walkTopDown().filter { it.isFile && it.name == name }.toList().single()

    /** The image is beside the app's own file, in the folder the launcher's argument names. */
    private fun assertPackaged(root: String) {
        val config = only(root, "demo.cfg")
        assertTrue("java-options=-splash:\$APPDIR/resources/splash.png" in config.readLines(), config.readText())
        val resources = File(config.parentFile, "resources")
        assertEquals("image", File(resources, "splash.png").readText())
        assertEquals("the app's own\n", File(resources, "library.txt").readText())
    }

    @Test
    fun `run, runRelease and both app images show the image, from a cached configuration too`() {
        project()
        addImage()
        val tasks = arrayOf("run", "runRelease", "createDistributable", "createReleaseDistributable")

        val first = build(*tasks)
        val second = build(*tasks)

        assertTrue("Reusing configuration cache." in second.output, second.output)
        val expected = listOf("-Djava.awt.headless=true", "-splash:${image.absolutePath}")
        listOf(first, second).forEach { assertEquals(expected + expected, it.arguments(), it.output) }
        assertPackaged("binaries/main/app")
        assertPackaged("binaries/main-release/app")
        if (hostPackageOs() == PackageOs.Linux) {
            build("prepareSystemJvmAppImage")
            assertPackaged("system-jvm-app-image/main")
        }
    }

    @Test
    fun `an image added at the default path is picked up in spite of a cached configuration`() {
        project()
        assertEquals(listOf("-Djava.awt.headless=true"), build("run").arguments())

        addImage()

        assertEquals(listOf("-Djava.awt.headless=true", "-splash:${image.absolutePath}"), build("run").arguments())
    }

    @Test
    fun `a generated image is built before it is shown`() {
        project()
        File(dir, "build.gradle.kts").appendText(
            """

            val draw = tasks.register("drawSplash") {
                val drawn = layout.buildDirectory.file("drawn/start.png")
                outputs.file(drawn)
                doLast { drawn.get().asFile.writeText("image") }
            }
            sageDesktopApp { splashImage.set(layout.file(draw.map { it.outputs.files.singleFile })) }
            """.trimIndent(),
        )

        val result = build("run", "createDistributable")

        assertEquals("-splash:${File(dir, "build/drawn/start.png")}", result.arguments().last(), result.output)
        assertPackaged("binaries/main/app")
    }

    @Test
    fun `an image that is missing, or meets one of the app's own resources, fails the packaging`() {
        project()
        addImage()
        write("staged/common/splash.png", "another image")
        val duplicate = runner("prepareAppResources").buildAndFail().output
        assertTrue("splash.png is a duplicate" in duplicate, duplicate)

        File(dir, "staged/common/splash.png").delete()
        File(dir, "build.gradle.kts").appendText("\nsageDesktopApp { splashImage.set(file(\"missing.png\")) }\n")
        val missing = runner("prepareAppResources").buildAndFail().output
        assertTrue("property 'sageSplashImage' specifies file" in missing && "doesn't exist" in missing, missing)
    }
}
