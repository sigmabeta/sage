import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ApplicationVariant
import io.github.reactivecircus.appversioning.tasks.GenerateAppVersionInfo
import net.sigmabeta.sage.plugins.components.CollectReleaseApks
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import java.io.File
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `sage.android.app` registers the release APK collector against the app-versioning plugin's output, in a real,
 * evaluated Android application project.
 */
class SageAndroidAppReleaseApksTest {
    private fun app(
        dir: File,
        minify: Boolean = true,
    ): Pair<Project, Map<String, ApplicationVariant>> {
        File(dir, "local.properties").writeText("sdk.dir=${androidSdk().path}\n")
        File(dir, "src/main").mkdirs()
        val project = sageTestProjectIn(dir, gitInit = false, "sage.android.app")
        project.extensions.getByType(ApplicationExtension::class.java).apply {
            namespace = "com.example.releaseapks"
            if (!minify) buildTypes.getByName("release").isMinifyEnabled = false
        }
        val variants = mutableMapOf<String, ApplicationVariant>()
        project.extensions.getByType(ApplicationAndroidComponentsExtension::class.java).onVariants { variants[it.name] = it }
        (project as ProjectInternal).evaluate()
        return project to variants
    }

    private fun androidSdk(): File {
        val fromEnv = listOf("ANDROID_HOME", "ANDROID_SDK_ROOT")
            .firstNotNullOfOrNull { System.getenv(it)?.takeIf(String::isNotBlank) }
        if (fromEnv != null) return File(fromEnv)
        val properties = Properties().apply { File("../../local.properties").reader().use(::load) }
        return File(checkNotNull(properties.getProperty("sdk.dir")) { "No Android SDK: set ANDROID_HOME or sdk.dir" })
    }

    @Test
    fun `with the release switch, the release variant gets the collector, named by the app-versioning plugin's output`() {
        val (project, _) = app(tempDir().also { File(it, "gradle.properties").writeText("sage.versioning.release=true\n") })
        val task = project.tasks.getByName("collectReleaseApks") as CollectReleaseApks
        val generate = project.tasks.getByName("generateAppVersionInfoForRelease") as GenerateAppVersionInfo

        assertEquals(
            File(project.layout.buildDirectory.get().asFile, "outputs/release-apks").canonicalFile,
            task.outputDirectory.get().asFile.canonicalFile,
        )
        assertEquals(
            generate.versionNameFile.get().asFile.canonicalFile,
            task.versionNameFile.get().asFile.canonicalFile,
        )
        assertFalse(task.syntheticVersionName.isPresent)
        assertEquals(project.rootProject.name, task.prefix.get())
    }

    @Test
    fun `an unminified release has no R8 mapping`() {
        val (project, _) = app(tempDir(), minify = false)
        val task = project.tasks.getByName("collectReleaseApks") as CollectReleaseApks

        assertFalse(task.mappingFile.isPresent)
    }

    @Test
    fun `debug gets no collector`() {
        val (project, _) = app(tempDir())

        assertFalse("collectDebugApks" in project.tasks.names)
        assertTrue("collectReleaseApks" in project.tasks.names)
    }

    @Test
    fun `the default prefix is the root project name`() {
        val (project, _) = app(tempDir())
        val task = project.tasks.getByName("collectReleaseApks") as CollectReleaseApks

        assertEquals(project.rootProject.name, task.prefix.get())
    }

    @Test
    fun `a release is minified by default, which wires the R8 mapping in`() {
        val (project, _) = app(tempDir())
        val task = project.tasks.getByName("collectReleaseApks") as CollectReleaseApks

        assertTrue(task.mappingFile.isPresent)
        assertTrue(task.mappingFile.get().asFile.path.endsWith("mapping/release/mapping.txt"), task.mappingFile.get().asFile.path)
    }

    @Test
    fun `by default the collector names the files with the variant's synthetic version name`() {
        val (project, _) = app(tempDir())
        val task = project.tasks.getByName("collectReleaseApks") as CollectReleaseApks

        assertFalse(task.versionNameFile.isPresent, "nothing reads the plugin's output")
        assertEquals("0.0.0-dev", task.syntheticVersionName.get())
        assertFalse(task.nightly.get(), "a dev build is not a nightly")
    }

    private fun tempDir(): File = kotlin.io.path.createTempDirectory("sage-release-apks").toFile()
}
