import com.android.build.api.dsl.LibraryExtension
import net.sigmabeta.sage.plugins.components.SageAndroidSdk
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What `sage.android.native` sets on a library module. The CMake path is set once the module's script has run, so
 * the tests that read it evaluate the project, which needs the Android SDK (`sage.test.androidSdk`): creating the
 * module's CMake tasks resolves the NDK, and so the SDK. No native code is built.
 */
class SageAndroidNativePluginTest {
    private val dir: File = Files.createTempDirectory("sage-native").toFile()

    @AfterTest
    fun deleteProject() {
        dir.deleteRecursively()
    }

    private fun project(): Project = sageTestProjectIn(directory = dir, gitInit = true, "sage.android.native")

    private fun Project.android(): LibraryExtension = extensions.getByType(LibraryExtension::class.java)

    private fun Project.sageAndroidNative(): SageAndroidNativeExtension =
        extensions.getByType(SageAndroidNativeExtension::class.java)

    /** Runs the module's [script] as its build script would, then evaluates the project. */
    private fun evaluated(
        properties: Map<String, String> = emptyMap(),
        script: Project.() -> Unit = {},
    ): Project {
        val sdk = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }
        File(dir, "local.properties").writeText("sdk.dir=$sdk\n")
        File(dir, "gradle.properties").writeText(
            properties.entries.joinToString("\n") { "${it.key}=${it.value}" } + "\n",
        )
        File(dir, "src/main/cpp").mkdirs()
        File(dir, "src/main/cpp/CMakeLists.txt").writeText("cmake_minimum_required(VERSION 3.22.1)\n")
        return project().also { project ->
            project.android().namespace = "com.example.nativelib"
            project.script()
            (project as ProjectInternal).evaluate()
        }
    }

    private fun Project.cmakePath(): File =
        assertNotNull(android().externalNativeBuild.cmake.path, "No CMake path was set").canonicalFile

    @Test
    fun `the plugin applies the Android library convention and adds its extension`() {
        val project = project()

        assertTrue(project.pluginManager.hasPlugin("sage.android"))
        assertTrue(project.pluginManager.hasPlugin("com.android.library"))
        assertNotNull(project.extensions.findByName("sageAndroidNative"))
    }

    @Test
    fun `the plugin turns prefab on`() {
        assertEquals(true, project().android().buildFeatures.prefab)
    }

    @Test
    fun `the plugin pins the NDK and CMake versions`() {
        val android = project().android()

        assertEquals(SageAndroidSdk.NDK, android.ndkVersion)
        assertEquals(SageAndroidSdk.CMAKE, android.externalNativeBuild.cmake.version)
    }

    @Test
    fun `CMake builds against the shared STL, and a module can add arguments`() {
        val arguments = project().android().defaultConfig.externalNativeBuild.cmake.arguments

        arguments += "-DSAGE_TEST=ON"

        assertEquals(listOf("-DANDROID_STL=c++_shared", "-DSAGE_TEST=ON"), arguments)
    }

    @Test
    fun `the CMake path defaults to the module's src main cpp CMakeLists`() {
        val project = evaluated()

        assertEquals(File(dir, "src/main/cpp/CMakeLists.txt").canonicalFile, project.cmakePath())
    }

    @Test
    fun `a CMake path set in the extension wins over the default`() {
        val project = evaluated {
            sageAndroidNative().cmakePath.set(layout.projectDirectory.file("native/CMakeLists.txt"))
        }

        assertEquals(File(dir, "native/CMakeLists.txt").canonicalFile, project.cmakePath())
    }

    @Test
    fun `a CMake path set in the android block wins over the extension`() {
        val project = evaluated {
            sageAndroidNative().cmakePath.set(layout.projectDirectory.file("native/CMakeLists.txt"))
            android().externalNativeBuild.cmake.path = file("other/CMakeLists.txt")
        }

        assertEquals(File(dir, "other/CMakeLists.txt").canonicalFile, project.cmakePath())
    }

    @Test
    fun `the extension's CMake path cannot change once it has been read`() {
        val project = evaluated()

        assertFailsWith<IllegalStateException> {
            project.sageAndroidNative().cmakePath.set(project.layout.projectDirectory.file("late/CMakeLists.txt"))
        }
    }

    @Test
    fun `with skipNative the CMake path stays unset by default`() {
        val project = evaluated(mapOf(SKIP_NATIVE to "true"))

        assertNull(project.android().externalNativeBuild.cmake.path)
    }

    @Test
    fun `with skipNative the CMake path stays unset when the extension sets one`() {
        val project = evaluated(mapOf(SKIP_NATIVE to "true")) {
            sageAndroidNative().cmakePath.set(layout.projectDirectory.file("native/CMakeLists.txt"))
        }

        assertNull(project.android().externalNativeBuild.cmake.path)
    }

    @Test
    fun `with skipNative the CMake path stays unset when the android block sets one`() {
        val project = evaluated(mapOf(SKIP_NATIVE to "true")) {
            sageAndroidNative().cmakePath.set(layout.projectDirectory.file("native/CMakeLists.txt"))
            android().externalNativeBuild.cmake.path = file("other/CMakeLists.txt")
        }

        assertNull(project.android().externalNativeBuild.cmake.path)
    }

    @Test
    fun `with skipNative the NDK is not pinned and the module can still set ABIs and CMake arguments`() {
        val project = evaluated(mapOf(SKIP_NATIVE to "true")) {
            android().apply {
                defaultConfig.ndk.abiFilters += listOf("arm64-v8a", "x86_64")
                defaultConfig.externalNativeBuild.cmake.arguments += "-DSAGE_TEST=ON"
            }
        }

        assertNotNull(project.extensions.findByName("sageAndroidNative"))
        assertNotEquals(SageAndroidSdk.NDK, project.android().ndkVersion)
        assertEquals(listOf("arm64-v8a", "x86_64"), project.android().defaultConfig.ndk.abiFilters.toList())
        assertEquals(listOf("-DSAGE_TEST=ON"), project.android().defaultConfig.externalNativeBuild.cmake.arguments)
    }

    @Test
    fun `skipNative false behaves as before`() {
        val project = evaluated(mapOf(SKIP_NATIVE to "false"))

        assertEquals(File(dir, "src/main/cpp/CMakeLists.txt").canonicalFile, project.cmakePath())
        assertEquals(SageAndroidSdk.NDK, project.android().ndkVersion)
        assertEquals(SageAndroidSdk.CMAKE, project.android().externalNativeBuild.cmake.version)
        assertEquals(true, project.android().buildFeatures.prefab)
    }

    private companion object {
        const val SKIP_NATIVE = "sage.android.skipNative"
    }
}
