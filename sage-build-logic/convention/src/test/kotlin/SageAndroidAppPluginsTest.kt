import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.TestExtension
import net.sigmabeta.sage.plugins.components.SageAndroidSdk
import org.gradle.api.Project
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SageAndroidAppPluginsTest {
    private fun project(vararg plugins: String): Project = sageTestProject(*plugins)

    /** A project whose build reads [properties] as its gradle.properties. */
    private fun projectWith(properties: String, vararg plugins: String): Project =
        sageTestProjectIn(directory = projectDir(properties), gitInit = true, *plugins)

    private fun projectDir(properties: String): File =
        Files.createTempDirectory("sage-app-plugin").toFile().apply {
            deleteOnExit()
            resolve("gradle.properties").writeText(properties)
        }

    @Test
    fun `the application plugin sets the SDK levels`() {
        val android = project("sage.android.app").extensions.getByType(ApplicationExtension::class.java)

        assertEquals(37, android.compileSdk)
        assertEquals(1, android.compileSdkMinor)
        assertEquals(26, android.defaultConfig.minSdk)
        assertEquals(36, android.defaultConfig.targetSdk)
    }

    @Test
    fun `the application plugin targets JVM 25 in Kotlin`() {
        val project = project("sage.android.app")

        val kotlin = project.extensions.getByType(KotlinAndroidProjectExtension::class.java)
        assertEquals(JvmTarget.JVM_25, kotlin.compilerOptions.jvmTarget.get())
    }

    @Test
    fun `the application and benchmark plugins pin the NDK by default`() {
        val app = project("sage.android.app").extensions.getByType(ApplicationExtension::class.java)
        val benchmark = project("sage.android.benchmark").extensions.getByType(TestExtension::class.java)

        assertEquals(SageAndroidSdk.NDK, app.ndkVersion)
        assertEquals(SageAndroidSdk.NDK, benchmark.ndkVersion)
    }

    @Test
    fun `skipNative true leaves the NDK unpinned for the application and benchmark plugins`() {
        listOf("sage.android.app", "sage.android.benchmark").forEach { plugin ->
            val project = projectWith(properties = "sage.android.skipNative=true\n", plugin)
            val android = project.extensions.getByName("android") as CommonExtension

            assertNotEquals(SageAndroidSdk.NDK, android.ndkVersion, plugin)
        }
    }

    @Test
    fun `the application and benchmark modules can still override the NDK version`() {
        val app = project("sage.android.app").extensions.getByType(ApplicationExtension::class.java)
        val benchmark = project("sage.android.benchmark").extensions.getByType(TestExtension::class.java)

        app.ndkVersion = "27.2.12479018"
        benchmark.ndkVersion = "27.2.12479018"

        assertEquals("27.2.12479018", app.ndkVersion)
        assertEquals("27.2.12479018", benchmark.ndkVersion)
    }

    @Test
    fun `the application plugin brings detekt and ktlint`() {
        val project = project("sage.android.app")

        assertTrue(project.pluginManager.hasPlugin("dev.detekt"))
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
    fun `the build info asset is off by default and its override prefixes are SAGE's`() {
        val app = project("sage.android.app").extensions.getByType(SageAndroidAppExtension::class.java)

        assertFalse(app.buildInfoAsset.get())
        assertEquals("SAGE_ANDROID_BUILD", app.overrideEnvironmentPrefix.get())
        assertEquals("sage.android.build", app.overridePropertyPrefix.get())
        assertEquals("unknown", app.fallbackBranch.get())
    }

    @Test
    fun `the ABI APK split is off by default`() {
        val app = project("sage.android.app").extensions.getByType(SageAndroidAppExtension::class.java)

        assertFalse(app.abiApks.get())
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
        assertEquals(1, android.compileSdkMinor)
    }

    @Test
    fun `the benchmark plugin sets the SDK levels, runner and self-instrumentation`() {
        val android = project("sage.android.benchmark").extensions.getByType(TestExtension::class.java)

        assertEquals(37, android.compileSdk)
        assertEquals(1, android.compileSdkMinor)
        assertEquals(26, android.defaultConfig.minSdk)
        assertEquals(36, android.defaultConfig.targetSdk)
        assertEquals("androidx.test.runner.AndroidJUnitRunner", android.defaultConfig.testInstrumentationRunner)
        assertEquals("EMULATOR", android.defaultConfig.testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"])
        assertEquals(true, android.experimentalProperties["android.experimental.self-instrumenting"])
    }

    @Test
    fun `the benchmark plugin targets JVM 25 in Kotlin`() {
        val project = project("sage.android.benchmark")

        val kotlin = project.extensions.getByType(KotlinAndroidProjectExtension::class.java)
        assertEquals(JvmTarget.JVM_25, kotlin.compilerOptions.jvmTarget.get())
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

        assertTrue(project.pluginManager.hasPlugin("dev.detekt"))
        assertTrue(project.pluginManager.hasPlugin("org.jlleitschuh.gradle.ktlint"))
    }

    @Test
    fun `warningsAsErrors makes Kotlin and lint warnings fail an app and a benchmark module`() {
        listOf("sage.android.app", "sage.android.benchmark").forEach { plugin ->
            val project = projectWith(properties = "warningsAsErrors=true", plugin)

            val kotlin = project.extensions.getByType(KotlinAndroidProjectExtension::class.java)
            assertTrue(kotlin.compilerOptions.allWarningsAsErrors.get(), plugin)
            val lint = (project.extensions.getByName("android") as CommonExtension).lint
            assertTrue(lint.warningsAsErrors, plugin)
            assertTrue(lint.abortOnError, plugin)
            assertEquals("sage-lint.xml", lint.lintConfig?.name, plugin)
        }
    }

    @Test
    fun `without warningsAsErrors warnings stay warnings`() {
        val project = project("sage.android.app")

        val kotlin = project.extensions.getByType(KotlinAndroidProjectExtension::class.java)
        assertFalse(kotlin.compilerOptions.allWarningsAsErrors.get())
        assertFalse(project.extensions.getByType(ApplicationExtension::class.java).lint.warningsAsErrors)
    }
}
