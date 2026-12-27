import com.android.build.api.dsl.LibraryExtension
import net.sigmabeta.sage.plugins.components.SageAndroidSdk
import org.gradle.api.Project
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** What `sage.android` sets on a library module, with and without native builds skipped. */
class SageAndroidModulePluginTest {
    /** Applies `sage.android` to a project whose build reads [properties] as its `gradle.properties`. */
    private fun project(properties: Map<String, String> = emptyMap()): Project {
        val dir = Files.createTempDirectory("sage-android-module").toFile().also { it.deleteOnExit() }
        File(dir, "gradle.properties").writeText(
            properties.entries.joinToString("\n") { "${it.key}=${it.value}" } + "\n",
        )
        return sageTestProjectIn(directory = dir, gitInit = true, "sage.android")
    }

    private fun Project.android(): LibraryExtension = extensions.getByType(LibraryExtension::class.java)

    @Test
    fun `the plugin pins the NDK by default`() {
        assertEquals(SageAndroidSdk.NDK, project().android().ndkVersion)
    }

    @Test
    fun `skipNative false still pins the NDK`() {
        assertEquals(SageAndroidSdk.NDK, project(mapOf(SKIP_NATIVE to "false")).android().ndkVersion)
    }

    @Test
    fun `a bare skipNative property still pins the NDK`() {
        assertEquals(SageAndroidSdk.NDK, project(mapOf(SKIP_NATIVE to "")).android().ndkVersion)
    }

    @Test
    fun `skipNative true leaves the NDK unpinned`() {
        assertNotEquals(SageAndroidSdk.NDK, project(mapOf(SKIP_NATIVE to "true")).android().ndkVersion)
    }

    private companion object {
        const val SKIP_NATIVE = "sage.android.skipNative"
    }
}
