import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.TestExtension
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.artifacts.VersionConstraint
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension
import java.lang.reflect.Proxy
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SageAndroidAppPluginsTest {
    private fun project(vararg plugins: String): Project =
        ProjectBuilder.builder().build().also { project ->
            // A project built in a test has no version catalog; the plugins read the ktlint version from it.
            project.extensions.add(VersionCatalogsExtension::class.java, "versionCatalogs", catalogWithKtlint("1.8.0"))
            plugins.forEach { project.pluginManager.apply(it) }
        }

    private inline fun <reified T> stub(crossinline answer: (String, Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            answer(method.name, args)
        } as T

    private fun catalogWithKtlint(version: String): VersionCatalogsExtension {
        val constraint = stub<VersionConstraint> { name, _ -> if (name == "getRequiredVersion") version else "" }
        val catalog = stub<VersionCatalog> { name, _ -> if (name == "findVersion") Optional.of(constraint) else null }
        return stub { name, _ -> if (name == "named") catalog else null }
    }

    @Test
    fun `the application plugin sets the SDK levels and Java 17`() {
        val android = project("sage.android.app").extensions.getByType(ApplicationExtension::class.java)

        assertEquals(37, android.compileSdk)
        assertEquals(26, android.defaultConfig.minSdk)
        assertEquals(36, android.defaultConfig.targetSdk)
    }

    @Test
    fun `the application plugin targets JVM 17 in Kotlin`() {
        val project = project("sage.android.app")

        val kotlin = project.extensions.getByType(KotlinAndroidProjectExtension::class.java)
        assertEquals(JvmTarget.JVM_17, kotlin.compilerOptions.jvmTarget.get())
    }

    @Test
    fun `the application plugin leaves the NDK version to the app`() {
        val android = project("sage.android.app").extensions.getByType(ApplicationExtension::class.java)

        assertNotEquals("29.0.14206865", android.ndkVersion)
    }

    @Test
    fun `the application plugin brings detekt and ktlint`() {
        val project = project("sage.android.app")

        assertTrue(project.pluginManager.hasPlugin("io.gitlab.arturbosch.detekt"))
        assertTrue(project.pluginManager.hasPlugin("org.jlleitschuh.gradle.ktlint"))
    }

    @Test
    fun `an app can override a default after applying the plugin`() {
        val android = project("sage.android.app").extensions.getByType(ApplicationExtension::class.java)

        android.defaultConfig.targetSdk = 35
        android.defaultConfig.minSdk = 28

        assertEquals(35, android.defaultConfig.targetSdk)
        assertEquals(28, android.defaultConfig.minSdk)
    }

    @Test
    fun `the compose application plugin turns Compose on without adding dependencies`() {
        val project = project("sage.android.app", "sage.compose.android.app")
        val android = project.extensions.getByType(ApplicationExtension::class.java)

        assertEquals(true, android.buildFeatures.compose)
        assertTrue(project.pluginManager.hasPlugin("org.jetbrains.kotlin.plugin.compose"))
        assertTrue(project.configurations.getByName("implementation").dependencies.isEmpty())
    }

    @Test
    fun `the compose application plugin works without the application plugin first`() {
        val android = project("sage.compose.android.app").extensions.getByType(ApplicationExtension::class.java)

        assertEquals(true, android.buildFeatures.compose)
        assertEquals(37, android.compileSdk)
    }

    @Test
    fun `the benchmark plugin sets the SDK levels, runner and self-instrumentation`() {
        val android = project("sage.android.benchmark").extensions.getByType(TestExtension::class.java)

        assertEquals(37, android.compileSdk)
        assertEquals(26, android.defaultConfig.minSdk)
        assertEquals(36, android.defaultConfig.targetSdk)
        assertEquals("androidx.test.runner.AndroidJUnitRunner", android.defaultConfig.testInstrumentationRunner)
        assertEquals("EMULATOR", android.defaultConfig.testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"])
        assertEquals(true, android.experimentalProperties["android.experimental.self-instrumenting"])
    }

    @Test
    fun `the benchmark plugin targets JVM 17 in Kotlin`() {
        val project = project("sage.android.benchmark")

        val kotlin = project.extensions.getByType(KotlinAndroidProjectExtension::class.java)
        assertEquals(JvmTarget.JVM_17, kotlin.compilerOptions.jvmTarget.get())
    }

    @Test
    fun `the benchmark build type is not debuggable, debug signed and falls back to release`() {
        val android = project("sage.android.benchmark").extensions.getByType(TestExtension::class.java)

        val benchmark = assertNotNull(android.buildTypes.findByName("benchmark"))
        assertFalse(benchmark.isDebuggable)
        assertEquals(android.signingConfigs.getByName("debug"), benchmark.signingConfig)
        assertEquals(listOf("release"), benchmark.matchingFallbacks)
    }

    @Test
    fun `the benchmark module can still set its target project and tune the build type`() {
        val android = project("sage.android.benchmark").extensions.getByType(TestExtension::class.java)

        android.targetProjectPath = ":app"
        android.buildTypes.getByName("benchmark").isDebuggable = true

        assertEquals(":app", android.targetProjectPath)
        assertTrue(android.buildTypes.getByName("benchmark").isDebuggable)
    }

    @Test
    fun `the benchmark plugin brings detekt and ktlint`() {
        val project = project("sage.android.benchmark")

        assertTrue(project.pluginManager.hasPlugin("io.gitlab.arturbosch.detekt"))
        assertTrue(project.pluginManager.hasPlugin("org.jlleitschuh.gradle.ktlint"))
    }
}
