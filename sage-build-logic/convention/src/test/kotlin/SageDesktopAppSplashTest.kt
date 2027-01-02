import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.Sync
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.compose.ComposeExtension
import org.jetbrains.compose.desktop.DesktopExtension
import org.jetbrains.compose.desktop.application.dsl.JvmApplication
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How `sageDesktopApp.splashImage` reaches Compose's tasks; [SageDesktopAppSplashBuildTest] runs them. */
class SageDesktopAppSplashTest {
    private val dir: File =
        Files.createTempDirectory("desktop-splash").toFile().canonicalFile.also { it.deleteOnExit() }

    private fun image(path: String): File = File(dir, path).apply {
        parentFile.mkdirs()
        writeText("image")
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

    private fun Project.assertShows(image: File) {
        launcherArgs().forEach { assertEquals(listOf("-splash:\$APPDIR/resources/splash.png"), it.splashes(), "$it") }
        runArgs().forEach { assertEquals(listOf("-splash:${image.absolutePath}"), it.splashes(), "$it") }
        assertTrue(image in appResources(), "${appResources()}")
    }

    @Test
    fun `the image at the default path is packaged and shown by every launcher and run task`() {
        val image = image("src/main/splash/splash.png")

        app().assertShows(image)
    }

    @Test
    fun `an image the app names wins over the one at the default path`() {
        image("src/main/splash/splash.png")
        val image = image("art/start.png")

        app(sageDesktopApp = { splashImage.set(image) }).assertShows(image)
    }

    @Test
    fun `the app's own resources and JVM arguments stay`() {
        val image = image("src/main/splash/splash.png")
        val library = image("staged/common/library.so")

        val project = app {
            jvmArgs("-Ddemo.path=\$APPDIR/resources")
            nativeDistributions { appResourcesRootDir.set(File(dir, "staged")) }
        }

        project.assertShows(image)
        assertEquals(setOf(library, image), project.appResources())
        (project.launcherArgs() + project.runArgs()).forEach {
            assertEquals(1, it.count { argument -> argument == "-Ddemo.path=\$APPDIR/resources" }, "$it")
        }
    }

    @Test
    fun `without an image nothing changes`() {
        val project = app()

        (project.launcherArgs() + project.runArgs()).forEach { assertEquals(emptyList(), it.splashes()) }
        assertEquals(emptySet(), project.appResources())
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
    }

    @Test
    fun `Compose without a desktop application gets none from the splash`() {
        image("src/main/splash/splash.png")
        val project = project()

        (project as ProjectInternal).evaluate()

        assertTrue(project.tasks.withType(AbstractJPackageTask::class.java).isEmpty())
    }
}
