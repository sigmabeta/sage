import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersion
import net.sigmabeta.sage.plugins.versioning.PrintAppVersion
import net.sigmabeta.sage.plugins.versioning.appPlatformOption
import net.sigmabeta.sage.plugins.versioning.renderAppVersion
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SageAppVersioningPluginTest {
    @Test
    fun `an app applies the plugin by its id, which puts the helper on the build script's classpath`() {
        val project = ProjectBuilder.builder().build()

        project.pluginManager.apply("sage.app.versioning")

        assertTrue(project.pluginManager.hasPlugin("sage.app.versioning"))
    }

    @Test
    fun `the plugin registers printAppVersion`() {
        val project = ProjectBuilder.builder().build()

        project.pluginManager.apply("sage.app.versioning")

        assertTrue(project.tasks.getByName("printAppVersion") is PrintAppVersion)
    }

    @Test
    fun `the version prints as stable key=value lines`() {
        assertEquals(
            "name=3.1.0-beta02.4\ncode=310320427\npackageVersion=3.1.0",
            renderAppVersion(AppVersion("3.1.0-beta02.4", 310320427, "3.1.0", fromTag = true)),
        )
        assertEquals("name=0.0.0\ncode=0\npackageVersion=1.0.0", renderAppVersion(AppVersion.FALLBACK))
    }

    @Test
    fun `the platform option names every platform in lower case, ignoring case`() {
        assertEquals(AppPlatform.Android, appPlatformOption("android"))
        assertEquals(AppPlatform.Desktop, appPlatformOption("Desktop"))
        assertEquals(AppPlatform.Web, appPlatformOption(" WEB "))
    }

    @Test
    fun `a missing or unknown platform fails and lists the valid ones`() {
        val missing = assertFailsWith<GradleException> { appPlatformOption(null) }
        assertTrue("--platform=<android|desktop|web>" in missing.message.orEmpty(), missing.message)

        val unknown = assertFailsWith<GradleException> { appPlatformOption("ios") }
        assertTrue("not 'ios'" in unknown.message.orEmpty(), unknown.message)
    }
}
