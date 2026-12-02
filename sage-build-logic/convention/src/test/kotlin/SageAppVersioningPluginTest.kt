import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.Test
import kotlin.test.assertTrue

class SageAppVersioningPluginTest {
    @Test
    fun `an app applies the plugin by its id, which puts the helper on the build script's classpath`() {
        val project = ProjectBuilder.builder().build()

        project.pluginManager.apply("sage.app.versioning")

        assertTrue(project.pluginManager.hasPlugin("sage.app.versioning"))
    }
}
