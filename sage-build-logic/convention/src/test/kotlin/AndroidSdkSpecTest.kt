import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import net.sigmabeta.sage.plugins.components.SageAndroidSdk
import net.sigmabeta.sage.plugins.components.configureAndroidLibraryDefaults
import java.io.File
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `gradle/android-sdk.properties` is what CI installs; [SageAndroidSdk] is what the conventions build with.
 * The build declares the file as an input of this test, so editing either side reruns it.
 */
class AndroidSdkSpecTest {
    private val spec: Map<String, List<String>> by lazy {
        val file = File(SPEC_PATH)
        assertTrue(file.isFile, "Expected the SDK spec at ${file.absolutePath}")
        val properties = Properties().apply { file.reader().use(::load) }
        properties.stringPropertyNames().associateWith { key -> properties.getProperty(key).trim().split(Regex("\\s+")) }
    }

    private fun versionsOf(prefix: String): List<String> =
        spec.values.flatten().filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }

    @Test
    fun `the spec has the two lists CI reads, and nothing else`() {
        assertEquals(setOf("packages", "native-packages"), spec.keys)
    }

    @Test
    fun `the spec installs the platform the conventions compile against`() {
        assertEquals(listOf("${SageAndroidSdk.COMPILE_SDK}.${SageAndroidSdk.COMPILE_SDK_MINOR}"), versionsOf("platforms;android-"))
    }

    @Test
    fun `the spec installs the build tools the conventions pin`() {
        assertEquals(listOf(SageAndroidSdk.BUILD_TOOLS), versionsOf("build-tools;"))
    }

    @Test
    fun `the spec installs the NDK the conventions default to`() {
        assertEquals(listOf(SageAndroidSdk.NDK), versionsOf("ndk;"))
    }

    @Test
    fun `the spec installs the CMake the native convention pins`() {
        assertEquals(listOf(SageAndroidSdk.CMAKE), versionsOf("cmake;"))
    }

    @Test
    fun `the conventions take compile SDK, build tools and NDK from the constants`() {
        // Only the library defaults, without the rest of sage.android: they are what the constants feed.
        val libraryProject = sageTestProject("com.android.library")
        val library = libraryProject.extensions.getByType(LibraryExtension::class.java)
        libraryProject.configureAndroidLibraryDefaults(library)
        assertEquals(SageAndroidSdk.COMPILE_SDK, library.compileSdk)
        assertEquals(SageAndroidSdk.COMPILE_SDK_MINOR, library.compileSdkMinor)
        assertEquals(SageAndroidSdk.BUILD_TOOLS, library.buildToolsVersion)
        assertEquals(SageAndroidSdk.NDK, library.ndkVersion)

        val app = sageTestProject("sage.android.app")
            .extensions.getByType(ApplicationExtension::class.java)
        assertEquals(SageAndroidSdk.COMPILE_SDK, app.compileSdk)
        assertEquals(SageAndroidSdk.COMPILE_SDK_MINOR, app.compileSdkMinor)
        assertEquals(SageAndroidSdk.BUILD_TOOLS, app.buildToolsVersion)
    }

    private companion object {
        /** Relative to the test's working directory, the convention project. */
        const val SPEC_PATH = "../../gradle/android-sdk.properties"
    }
}
