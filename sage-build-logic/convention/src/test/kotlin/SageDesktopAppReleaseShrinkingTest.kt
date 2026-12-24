import net.sigmabeta.sage.plugins.desktop.JDK_CLASSES_TASK
import net.sigmabeta.sage.plugins.desktop.LIBRARY_PROGUARD_RULES_TASK
import net.sigmabeta.sage.plugins.desktop.SHARED_PROGUARD_RULES_TASK
import net.sigmabeta.sage.plugins.desktop.libraryProguardRules
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.compose.ComposeExtension
import org.jetbrains.compose.desktop.DesktopExtension
import org.jetbrains.compose.desktop.application.dsl.ProguardSettings
import org.jetbrains.compose.desktop.application.tasks.AbstractProguardTask
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What `sage.desktop.app` gives ProGuard for the release packages, and how a module opts out, in evaluated projects. */
class SageDesktopAppReleaseShrinkingTest {
    private val dir: File = Files.createTempDirectory("sage-desktop-shrinking").toFile().also { it.deleteOnExit() }

    /** An evaluated desktop app module that sets [optimize] and does [proguard] to its release build type. */
    private fun app(optimize: Boolean? = null, proguard: ProguardSettings.() -> Unit = {}): Project =
        ProjectBuilder.builder().withProjectDir(dir).withName("app").build().also { project ->
            listOf(
                "org.jetbrains.kotlin.jvm",
                "org.jetbrains.kotlin.plugin.compose",
                "org.jetbrains.compose",
                "sage.desktop.app",
            ).forEach { project.pluginManager.apply(it) }
            optimize?.let { project.extensions.getByType(SageDesktopAppExtension::class.java).optimizeRelease.set(it) }
            project.extensions.getByType(ComposeExtension::class.java).extensions.getByType(DesktopExtension::class.java).application {
                mainClass = "com.example.desktop.MainKt"
                proguard(buildTypes.release.proguard)
            }
            (project as ProjectInternal).evaluate()
        }

    private fun Project.proguard(): AbstractProguardTask = tasks.withType(AbstractProguardTask::class.java).single()

    /** The rules files ProGuard reads, but for the JDK's classes, which depend on the JDK that runs the test. */
    private fun Project.ruleFiles(): List<String> =
        proguard().configurationFiles.map { it.name }.filter { it != "jdk-classes.pro" }

    @Test
    fun `only the release build type is shrunk, with the shared rules and the libraries'`() {
        val project = app()

        assertEquals("proguardReleaseJars", project.proguard().name)
        assertEquals(listOf(SHARED, LIBRARIES), project.ruleFiles())
    }

    @Test
    fun `names stay readable`() {
        assertTrue(app().proguard().dontobfuscate.get())
    }

    @Test
    fun `the optimizer runs only when the app asks for it and Compose's block doesn't refuse it`() {
        assertTrue(app().proguard().dontoptimize.get())
        assertFalse(app(optimize = true).proguard().dontoptimize.get())
        assertTrue(app(optimize = true) { optimize.set(false) }.proguard().dontoptimize.get())
    }

    @Test
    fun `the module's proguard-rules file is used when it exists`() {
        File(dir, "proguard-rules.pro").writeText("# the app's own rules\n")

        assertEquals(listOf(SHARED, LIBRARIES, "proguard-rules.pro"), app().ruleFiles())
    }

    @Test
    fun `what the app sets in Compose's block is kept`() {
        val project = app {
            obfuscate.set(true)
            version.set("7.7.0")
            configurationFiles.from("extra.pro")
        }

        assertFalse(project.proguard().dontobfuscate.get())
        assertEquals("7.7.0", project.proguard().proguardVersion.get())
        assertEquals(setOf(SHARED, LIBRARIES, "extra.pro"), project.ruleFiles().toSet())
    }

    @Test
    fun `turning ProGuard off in Compose's block is the whole opt-out`() {
        val project = app { isEnabled.set(false) }

        assertTrue(project.tasks.withType(AbstractProguardTask::class.java).isEmpty())
        assertTrue("createReleaseDistributable" in project.tasks.names)
        listOf(SHARED_PROGUARD_RULES_TASK, LIBRARY_PROGUARD_RULES_TASK, JDK_CLASSES_TASK).forEach {
            assertFalse(it in project.tasks.names, it)
        }
    }

    @Test
    fun `every rules file a library ships is collected under its name, and nothing else is`() {
        val library = jar(
            "library.jar",
            "META-INF/proguard/b.pro" to "-keep class B",
            "META-INF/proguard/a.pro" to "-keep class A\n",
            "META-INF/com.android.tools/r8/r8.pro" to "-keep class ForR8",
            "b.pro" to "-keep class Elsewhere",
        )

        assertEquals(
            """
            # The ProGuard rules the app's libraries ship.

            # library.jar: META-INF/proguard/a.pro
            -keep class A

            # library.jar: META-INF/proguard/b.pro
            -keep class B

            """.trimIndent(),
            libraryProguardRules(listOf(jar("plain.jar", "readme.txt" to "none"), library, File(dir, "absent.jar"))),
        )
    }

    private fun jar(name: String, vararg entries: Pair<String, String>): File = File(dir, name).also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (path, text) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }

    private companion object {
        const val SHARED = "sage-desktop-app-rules.pro"
        const val LIBRARIES = "library-rules.pro"
    }
}
