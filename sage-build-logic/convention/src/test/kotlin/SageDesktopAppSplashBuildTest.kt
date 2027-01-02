import net.sigmabeta.sage.plugins.desktop.PackageOs
import net.sigmabeta.sage.plugins.desktop.hostPackageOs
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
    private val squareIcon = File(dir, "src/main/resources/icons/app.png")
    private val wideIcon = File(dir, "src/main/resources/icons/wide.png")
    private val stampedSplash = File(dir, "build/generated/sage/debugStripes/splash/splash.png")

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    private fun writePng(file: File, width: Int, height: Int) {
        writeImage(file, width, height, "png")
    }

    private fun writeImage(file: File, width: Int, height: Int, format: String) {
        file.parentFile.mkdirs()
        val type = if (format == "jpg") BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_INT_ARGB
        val picture = BufferedImage(width, height, type)
        val graphics = picture.createGraphics()
        graphics.color = Color(30, 120, 200)
        graphics.fillRoundRect(0, 0, width, height, width / 5, height / 5)
        graphics.dispose()
        ImageIO.write(picture, format, file)
    }

    private fun git(vararg args: String) {
        val arguments = listOf(
            "git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false",
            "-c", "tag.gpgsign=false",
        ) + args
        val process = ProcessBuilder(arguments)
            .directory(dir)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.toList()} failed: $output" }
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
        write("src/main/resources/keep.txt", "keep")
        writePng(squareIcon, 100, 100)
        writePng(wideIcon, 120, 60)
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
        write(".gitignore", ".gradle/\nbuild/\n.kotlin/")
        git("init", "-q")
        git("add", "-A")
        git("commit", "-q", "-m", "first")
        git("tag", "1.2.0")
    }

    private fun addImage() {
        writePng(image, 100, 100)
    }

    private fun runner(vararg arguments: String): GradleRunner = GradleRunner.create()
        .withProjectDir(dir)
        .withPluginClasspath()
        .withArguments(*arguments, "--configuration-cache", "--stacktrace", *mavenMirrorArguments())

    private fun build(vararg arguments: String): BuildResult = runner(*arguments).build()

    private fun freshRunner(environment: Map<String, String>, vararg arguments: String): GradleRunner =
        GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withTestKitDir(
                Files.createTempDirectory("desktop-display-testkit").toFile().also { it.deleteOnExit() },
            )
            .withEnvironment(System.getenv() + environment)
            .withArguments(*arguments, "--configuration-cache", "--stacktrace", *mavenMirrorArguments())

    /** The JVM arguments the app printed, of those it looks for. */
    private fun BuildResult.arguments(): List<String> =
        output.lines().filter { it.startsWith("argument=") }.map { it.substringAfter('=') }

    /** The one file named [name] under [root], a path in the build folder. */
    private fun only(root: String, name: String): File =
        File(dir, "build/compose/$root").walkTopDown().filter { it.isFile && it.name == name }.toList().single()

    private fun hasStripes(file: File): Boolean {
        val picture = ImageIO.read(file)
        var black = 0
        var white = 0
        for (y in picture.height * 86 / 100 until picture.height) {
            for (x in 0 until picture.width) {
                val pixel = picture.getRGB(x, y)
                if (pixel ushr 24 == 0) continue
                when (pixel and 0xFFFFFF) {
                    0x111111 -> black++
                    0xFFFFFF -> white++
                }
            }
        }
        return black > 0 && white > 0
    }

    /** The image is beside the app's own file, in the folder the launcher's argument names. */
    private fun assertPackaged(root: String, stamped: Boolean) {
        val config = only(root, "demo.cfg")
        assertTrue("java-options=-splash:\$APPDIR/resources/splash.png" in config.readLines(), config.readText())
        val resources = File(config.parentFile, "resources")
        val packaged = File(resources, "splash.png")
        if (stamped) {
            assertTrue(hasStripes(packaged), "$packaged is not stamped")
            assertFalse(packaged.readBytes().contentEquals(image.readBytes()))
        } else {
            assertContentEquals(image.readBytes(), packaged.readBytes())
        }
        assertEquals("the app's own\n", File(resources, "library.txt").readText())
    }

    /** What `processResources` puts in `build/resources/main`: the icons replaced, everything else as it was. */
    private fun assertProcessed(stamped: Boolean) {
        val resources = File(dir, "build/resources/main")
        assertEquals("keep\n", File(resources, "keep.txt").readText())
        val icons = File(resources, "icons")
        assertEquals(setOf("app.png", "wide.png"), icons.listFiles().orEmpty().map { it.name }.toSet())
        val processed = File(icons, "app.png")
        if (stamped) {
            assertTrue(hasStripes(processed), "$processed is not stamped")
            assertFalse(processed.readBytes().contentEquals(squareIcon.readBytes()))
        } else {
            assertContentEquals(squareIcon.readBytes(), processed.readBytes())
        }
        assertContentEquals(wideIcon.readBytes(), File(icons, "wide.png").readBytes())
    }

    @Test
    fun `dev runs, images and processed icons use stamped files, from a cached configuration too`() {
        project()
        addImage()
        val tasks = arrayOf(
            "processResources",
            "run",
            "runRelease",
            "createDistributable",
            "createReleaseDistributable",
        )

        val first = build(*tasks)
        val second = build(*tasks)

        assertTrue("Reusing configuration cache." in second.output, second.output)
        val expected = listOf("-Djava.awt.headless=true", "-splash:${stampedSplash.absolutePath}")
        listOf(first, second).forEach {
            assertEquals(expected + expected, it.arguments(), it.output)
        }
        assertTrue(hasStripes(stampedSplash), "$stampedSplash is not stamped")
        assertFalse(stampedSplash.readBytes().contentEquals(image.readBytes()))
        assertProcessed(stamped = true)
        assertPackaged("binaries/main/app", stamped = true)
        assertPackaged("binaries/main-release/app", stamped = true)
        if (hostPackageOs() == PackageOs.Linux) {
            build("prepareSystemJvmAppImage")
            assertPackaged("system-jvm-app-image/main", stamped = true)
        }
    }

    @Test
    fun `an image added at the default path is picked up in spite of a cached configuration`() {
        project()
        assertEquals(listOf("-Djava.awt.headless=true"), build("run").arguments())

        addImage()

        val result = build("run")
        assertEquals(listOf("-Djava.awt.headless=true", "-splash:${stampedSplash.absolutePath}"), result.arguments())
        assertTrue(hasStripes(stampedSplash), "$stampedSplash is not stamped")
    }

    @Test
    fun `a generated image is built before it is shown`() {
        project()
        addImage()
        File(dir, "build.gradle.kts").appendText(
            """

            val draw = tasks.register("drawSplash") {
                val source = layout.projectDirectory.file("src/main/splash/splash.png")
                val drawn = layout.buildDirectory.file("drawn/start.png")
                outputs.file(drawn)
                doLast {
                    val out = drawn.get().asFile
                    out.parentFile.mkdirs()
                    out.writeBytes(source.asFile.readBytes())
                }
            }
            sageDesktopApp { splashImage.set(layout.file(draw.map { it.outputs.files.singleFile })) }
            """.trimIndent(),
        )

        val result = build("run", "createDistributable")
        val shown = File(dir, "build/generated/sage/debugStripes/splash/start.png")

        assertEquals("-splash:${shown.absolutePath}", result.arguments().last(), result.output)
        assertTrue(hasStripes(shown), "$shown is not stamped")
        assertPackaged("binaries/main/app", stamped = true)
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
        assertTrue("missing.png" in missing && "doesn't exist" in missing, missing)
    }

    @Test
    fun `a dev build with a non-square gif splash packages it and points at an existing file`() {
        project()
        val gif = File(dir, "src/main/splash/splash.gif")
        writeImage(gif, 120, 80, "gif")
        File(dir, "build.gradle.kts").appendText(
            "\nsageDesktopApp { splashImage.set(file(\"src/main/splash/splash.gif\")) }\n",
        )

        val result = build("run", "createDistributable")
        val shown = File(result.arguments().single { it.startsWith("-splash:") }.removePrefix("-splash:"))

        assertTrue(shown.isFile, "$shown does not exist")
        assertEquals("splash.gif", shown.name)
        assertContentEquals(gif.readBytes(), shown.readBytes())
        val packaged = File(only("binaries/main/app", "demo.cfg").parentFile, "resources/splash.png")
        assertContentEquals(gif.readBytes(), packaged.readBytes())
    }

    @Test
    fun `a dev build with a square jpg splash stamps it and points at an existing file`() {
        project()
        val jpg = File(dir, "src/main/splash/splash.jpg")
        writeImage(jpg, 100, 100, "jpg")
        File(dir, "build.gradle.kts").appendText(
            "\nsageDesktopApp { splashImage.set(file(\"src/main/splash/splash.jpg\")) }\n",
        )

        val result = build("run", "createDistributable")
        val shown = File(result.arguments().single { it.startsWith("-splash:") }.removePrefix("-splash:"))

        assertTrue(shown.isFile, "$shown does not exist")
        assertEquals("splash.jpg", shown.name)
        assertTrue(hasStripes(shown), "$shown is not stamped")
        val packaged = File(only("binaries/main/app", "demo.cfg").parentFile, "resources/splash.png")
        assertTrue(hasStripes(packaged), "$packaged is not stamped")
        assertFalse(packaged.readBytes().contentEquals(jpg.readBytes()))
    }

    @Test
    fun `a fresh daemon stamps with a DISPLAY that points at no server`() {
        project()
        addImage()

        freshRunner(mapOf("DISPLAY" to ":65530"), "processResources", "prepareAppResources").build()

        assertTrue(hasStripes(stampedSplash), "$stampedSplash is not stamped")
        assertProcessed(stamped = true)
    }

    private fun assertUnmarked(mode: String) {
        project()
        addImage()

        val result = build("processResources", "run", "createDistributable", mode)

        assertEquals(
            listOf("-Djava.awt.headless=true", "-splash:${image.absolutePath}"),
            result.arguments(),
            result.output,
        )
        assertProcessed(stamped = false)
        assertPackaged("binaries/main/app", stamped = false)
        assertFalse(stampedSplash.exists(), "$stampedSplash exists")
    }

    @Test
    fun `a release build keeps the splash and the icons byte for byte`() {
        assertUnmarked("-Psage.versioning.release=true")
    }

    @Test
    fun `a nightly build keeps the splash and the icons byte for byte`() {
        assertUnmarked("-Psage.versioning.nightly=261210")
    }
}
