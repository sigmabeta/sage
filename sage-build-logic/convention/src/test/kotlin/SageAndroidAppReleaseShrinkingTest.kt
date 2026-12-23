import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ApplicationVariant
import net.sigmabeta.sage.plugins.android.SHARED_R8_RULES_TASK
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What `sage.android.app` minifies and shrinks by default, and how a module opts out, in real, evaluated projects. */
class SageAndroidAppReleaseShrinkingTest {
    private val dir: File = Files.createTempDirectory("sage-release-shrinking").toFile().also { it.deleteOnExit() }

    /** An evaluated app module whose script does [android] after applying the plugin. */
    private fun app(android: ApplicationExtension.() -> Unit = {}): App {
        val sdk = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }
        File(dir, "local.properties").writeText("sdk.dir=$sdk\n")
        val project = sageTestProjectIn(dir, gitInit = false, "sage.android.app")
        project.extensions.getByType(ApplicationExtension::class.java).apply {
            namespace = "com.example.shrinking"
            android()
        }
        val variants = mutableMapOf<String, ApplicationVariant>()
        project.extensions.getByType(ApplicationAndroidComponentsExtension::class.java).onVariants { variants[it.name] = it }
        (project as ProjectInternal).evaluate()
        return App(project, variants)
    }

    private class App(private val project: Project, private val variants: Map<String, ApplicationVariant>) {
        fun variant(name: String): ApplicationVariant = variants.getValue(name)

        /** The names of the rules files [buildType] lists, without the version AGP adds to its default file's. */
        fun ruleFiles(buildType: String): List<String> =
            project.extensions.getByType(ApplicationExtension::class.java).buildTypes.getByName(buildType)
                .proguardFiles.map { it.name.replace(Regex("(?<=\\.txt)-.*"), "") }

        /** Whether [variant]'s R8 task takes the shared rules, which only their task's run could show by name. */
        fun hasSharedRules(variant: String): Boolean {
            val r8 = project.tasks.findByName("minify${variant.replaceFirstChar(Char::uppercaseChar)}WithR8") ?: return false
            return r8.taskDependencies.getDependencies(r8).any { it.name == SHARED_R8_RULES_TASK }
        }

        fun assertShrunk(expected: Boolean, name: String) {
            assertEquals(expected, variant(name).isMinifyEnabled, "$name minified")
            assertEquals(expected, variant(name).shrinkResources, "$name resources shrunk")
            assertEquals(expected, hasSharedRules(name), "$name has the shared rules")
        }
    }

    @Test
    fun `release is minified and shrunk with the optimize defaults and the shared rules, and debug is neither`() {
        val app = app()

        app.assertShrunk(true, "release")
        assertEquals(listOf(OPTIMIZE_DEFAULTS), app.ruleFiles("release"))
        app.assertShrunk(false, "debug")
    }

    @Test
    fun `the module's proguard-rules file is used when it exists`() {
        File(dir, "proguard-rules.pro").writeText("# the app's own rules\n")

        assertEquals(listOf(OPTIMIZE_DEFAULTS, "proguard-rules.pro"), app().ruleFiles("release"))
    }

    @Test
    fun `turning minification off is the whole opt-out`() {
        app { buildTypes.getByName("release").isMinifyEnabled = false }.assertShrunk(false, "release")
    }

    @Test
    fun `resource shrinking can be turned off alone`() {
        val app = app { buildTypes.getByName("release").isShrinkResources = false }

        assertTrue(app.variant("release").isMinifyEnabled)
        assertFalse(app.variant("release").shrinkResources)
        assertTrue(app.hasSharedRules("release"))
    }

    @Test
    fun `a benchmark type made from release inherits it all`() {
        val app = app { buildTypes.create("benchmark") { initWith(buildTypes.getByName("release")) } }

        app.assertShrunk(true, "benchmark")
        assertEquals(listOf(OPTIMIZE_DEFAULTS), app.ruleFiles("benchmark"))
    }

    @Test
    fun `a benchmark type made from release can opt out by itself`() {
        val app = app {
            buildTypes.create("benchmark") {
                initWith(buildTypes.getByName("release"))
                isMinifyEnabled = false
            }
        }

        app.assertShrunk(false, "benchmark")
        app.assertShrunk(true, "release")
    }

    private companion object {
        const val OPTIMIZE_DEFAULTS = "proguard-android-optimize.txt"
    }
}
