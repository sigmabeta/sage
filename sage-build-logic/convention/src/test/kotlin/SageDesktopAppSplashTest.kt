import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.Sync
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.compose.ComposeExtension
import org.jetbrains.compose.desktop.DesktopExtension
import org.jetbrains.compose.desktop.application.dsl.JvmApplication
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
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

/** How `sageDesktopApp.splashImage` reaches Compose's tasks; [SageDesktopAppSplashBuildTest] runs them. */
class SageDesktopAppSplashTest {
    private val dir: File =
        Files.createTempDirectory("desktop-splash").toFile().canonicalFile.also { it.deleteOnExit() }

    private fun image(path: String, width: Int = 64, height: Int = 64): File = File(dir, path).apply {
        parentFile.mkdirs()
        val picture = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val graphics = picture.createGraphics()
        graphics.color = Color(30, 120, 200)
        graphics.fillRoundRect(0, 0, width, height, width / 4, height / 4)
        graphics.dispose()
        ImageIO.write(picture, "png", this)
    }

    private fun text(path: String, content: String): File = File(dir, path).apply {
        parentFile.mkdirs()
        writeText(content)
    }

    private fun gradleProperties(text: String) {
        File(dir, "gradle.properties").writeText(text.trimIndent() + "\n")
    }

    private fun project(): Project {
        val project = ProjectBuilder.builder().withProjectDir(dir).withName("app").build()
        listOf(
            "org.jetbrains.kotlin.jvm",
            "org.jetbrains.kotlin.plugin.compose",
            "org.jetbrains.compose",
            "sage.desktop.app",
        ).forEach { project.pluginManager.apply(it) }
        return project
    }

    private fun app(
        sageDesktopApp: SageDesktopAppExtension.() -> Unit = {},
        application: JvmApplication.() -> Unit = {},
    ): Project = project().also { project ->
        project.extensions.getByType(SageDesktopAppExtension::class.java).apply {
            buildInfoPackage.set("com.example.desktop")
            sageDesktopApp()
        }
        val compose = project.extensions.getByType(ComposeExtension::class.java)
        compose.extensions.getByType(DesktopExtension::class.java).application {
            mainClass = "com.example.desktop.MainKt"
            application()
        }
        (project as ProjectInternal).evaluate()
    }

    private fun Project.launcherArgs(): List<List<String>> =
        listOf("createDistributableImpl", "createReleaseDistributableImpl").map {
            (tasks.getByName(it) as AbstractJPackageTask).launcherJvmArgs.get()
        }

    private fun Project.runArgs(): List<List<String>> = listOf("run", "runRelease").map { name ->
        val run = tasks.getByName(name) as JavaExec
        run.jvmArgs.orEmpty() + run.jvmArgumentProviders.flatMap { it.asArguments() }
    }

    private fun Project.appResources(): Set<File> = (tasks.getByName("prepareAppResources") as Sync).source.files

    private fun List<String>.splashes(): List<String> = filter { it.startsWith("-splash:") }

    private fun Project.runTask(name: String) {
        val task = tasks.getByName(name)
        task.actions.forEach { it.execute(task) }
    }

    private fun stampedSplash(name: String = "splash.png"): File =
        File(dir, "build/generated/sage/debugStripes/splash/$name")

    private fun Project.assertShows(image: File) {
        launcherArgs().forEach { assertEquals(listOf("-splash:\$APPDIR/resources/splash.png"), it.splashes(), "$it") }
        runArgs().forEach { assertEquals(listOf("-splash:${image.absolutePath}"), it.splashes(), "$it") }
        assertTrue(image in appResources(), "${appResources()}")
    }

    @Test
    fun `the image at the default path is stamped in a dev build and shown by every launcher and run task`() {
        image("src/main/splash/splash.png")

        val project = app()
        project.runTask("stampDebugSplash")

        project.assertShows(stampedSplash())
        assertFalse(File(dir, "src/main/splash/splash.png") in project.appResources())
    }

    @Test
    fun `an image the app names wins over the one at the default path`() {
        image("src/main/splash/splash.png")
        image("art/start.png")

        val project = app(sageDesktopApp = { splashImage.set(File(dir, "art/start.png")) })
        project.runTask("stampDebugSplash")

        project.assertShows(stampedSplash("start.png"))
        assertFalse(stampedSplash("splash.png").exists())
    }

    @Test
    fun `the app's own resources and JVM arguments stay`() {
        image("src/main/splash/splash.png")
        val library = text("staged/common/library.so", "library")

        val project = app {
            jvmArgs("-Ddemo.path=\$APPDIR/resources")
            nativeDistributions { appResourcesRootDir.set(File(dir, "staged")) }
        }
        project.runTask("stampDebugSplash")

        project.assertShows(stampedSplash())
        assertEquals(setOf(library, stampedSplash()), project.appResources())
        (project.launcherArgs() + project.runArgs()).forEach {
            assertEquals(1, it.count { argument -> argument == "-Ddemo.path=\$APPDIR/resources" }, "$it")
        }
    }

    @Test
    fun `without an image nothing changes`() {
        val project = app()

        (project.launcherArgs() + project.runArgs()).forEach { assertEquals(emptyList(), it.splashes()) }
        assertEquals(emptySet(), project.appResources())
        assertFalse("stampDebugSplash" in project.tasks.names)
        listOf("run", "runRelease").forEach { name ->
            assertTrue((project.tasks.getByName(name) as JavaExec).jvmArgumentProviders.isEmpty(), name)
        }
    }

    @Test
    fun `an app's own splash argument wins, and SAGE's image is not packaged beside it`() {
        val image = image("src/main/splash/splash.png")
        val own = "-splash:\$APPDIR/resources/own.png"

        val project = app { jvmArgs(own) }

        (project.launcherArgs() + project.runArgs()).forEach { assertEquals(listOf(own), it.splashes()) }
        assertFalse(image in project.appResources())
        assertFalse(stampedSplash() in project.appResources())
        assertFalse("stampDebugSplash" in project.tasks.names)
    }

    @Test
    fun `Compose without a desktop application gets none from the splash`() {
        image("src/main/splash/splash.png")
        val project = project()

        (project as ProjectInternal).evaluate()

        assertTrue(project.tasks.withType(AbstractJPackageTask::class.java).isEmpty())
    }

    @Test
    fun `a release build keeps the app's own splash and starts no stripe task`() {
        gradleProperties("sage.versioning.release=true")
        val image = image("src/main/splash/splash.png")

        val project = app()

        assertFalse("stampDebugSplash" in project.tasks.names)
        assertFalse("stampDebugIcons" in project.tasks.names)
        project.assertShows(image)
    }

    @Test
    fun `a nightly build keeps the app's own splash and starts no stripe task`() {
        gradleProperties("sage.versioning.nightly=260105")
        val image = image("src/main/splash/splash.png")

        val project = app()

        assertFalse("stampDebugSplash" in project.tasks.names)
        assertFalse("stampDebugIcons" in project.tasks.names)
        project.assertShows(image)
    }

    @Test
    fun `a stamped image has stripes in the bottom band, is unchanged above it and keeps transparent corners`() {
        val source = image("src/main/splash/splash.png", 100, 100)
        val project = app()

        project.runTask("stampDebugSplash")

        val original = ImageIO.read(source)
        val stamped = ImageIO.read(stampedSplash())
        assertEquals(100, stamped.width)
        assertEquals(100, stamped.height)
        for (y in 0 until 86) {
            for (x in 0 until 100) {
                assertEquals(original.getRGB(x, y), stamped.getRGB(x, y), "pixel ($x, $y) above the band")
            }
        }
        listOf(0 to 0, 99 to 0, 0 to 99, 99 to 99).forEach { (x, y) ->
            assertEquals(0, stamped.getRGB(x, y) ushr 24, "corner ($x, $y)")
        }
        var black = 0
        var white = 0
        for (y in 86 until 100) {
            for (x in 0 until 100) {
                val pixel = stamped.getRGB(x, y)
                if (pixel ushr 24 == 0) continue
                when (pixel and 0xFFFFFF) {
                    0x111111 -> black++
                    0xFFFFFF -> white++
                }
            }
        }
        assertTrue(black > 0, "no black stripe pixels in the band")
        assertTrue(white > 0, "no white stripe pixels in the band")
    }

    @Test
    fun `a partly transparent pixel in the band keeps its alpha`() {
        val source = File(dir, "src/main/splash/splash.png").apply { parentFile.mkdirs() }
        val picture = BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB)
        picture.setRGB(50, 99, (128 shl 24) or 0x336699)
        ImageIO.write(picture, "png", source)
        val project = app()

        project.runTask("stampDebugSplash")

        val stamped = ImageIO.read(stampedSplash())
        val pixel = stamped.getRGB(50, 99)
        assertEquals(128, pixel ushr 24, "partly transparent pixel alpha")
        assertEquals(0x111111, pixel and 0xFFFFFF, "stripe colour over the pixel")
        assertEquals(0, stamped.getRGB(50, 98) ushr 24, "transparent neighbour alpha")
    }

    @Test
    fun `a square icon is stamped and a non-square icon stays as it is`() {
        val square = image("src/main/resources/icons/app.png", 100, 100)
        val wide = image("src/main/resources/icons/wide.png", 120, 60)
        val project = app()

        project.runTask("stampDebugIcons")

        val icons = File(dir, "build/generated/sage/debugStripes/icons")
        assertFalse(File(icons, "app.png").readBytes().contentEquals(square.readBytes()))
        assertContentEquals(wide.readBytes(), File(icons, "wide.png").readBytes())
    }
}
