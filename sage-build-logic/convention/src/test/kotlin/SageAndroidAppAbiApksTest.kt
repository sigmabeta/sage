import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.internal.project.ProjectInternal
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What `sage.android.app` does with `abiApks`, in real, evaluated Android application projects. */
class SageAndroidAppAbiApksTest {
    /** An evaluated app module, with [abiApks] set when not null and [android] applied in the module's script. */
    private fun app(
        abiApks: Boolean? = null,
        android: ApplicationExtension.() -> Unit = {},
    ): ApplicationExtension {
        val sdk = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }
        val dir: File = Files.createTempDirectory("sage-abi-apks").toFile().also { it.deleteOnExit() }
        File(dir, "local.properties").writeText("sdk.dir=$sdk\n")
        File(dir, "src/main").mkdirs()
        val project = sageTestProjectIn(dir, gitInit = false, "sage.android.app")
        val extension = project.extensions.getByType(ApplicationExtension::class.java)
        extension.namespace = "com.example.abiapks"
        if (abiApks != null) project.extensions.getByType(SageAndroidAppExtension::class.java).abiApks.set(abiApks)
        extension.android()
        (project as ProjectInternal).evaluate()
        return extension
    }

    @Test
    fun `without abiApks splits are off`() {
        val android = app()

        assertFalse(android.splits.abi.isEnable)
        assertFalse(android.splits.abi.isUniversalApk)
    }

    @Test
    fun `without abiApks a module's own splits are left alone`() {
        val android = app {
            splits.abi {
                isEnable = true
                reset()
                include("armeabi-v7a")
                isUniversalApk = true
            }
        }

        assertTrue(android.splits.abi.isEnable)
        assertTrue(android.splits.abi.isUniversalApk)
        assertEquals(setOf("armeabi-v7a"), android.splits.abiFilters.toSet())
    }

    @Test
    fun `abiApks splits exactly arm64-v8a and x86_64 with no universal APK`() {
        val android = app(abiApks = true) {
            splits.abi {
                isEnable = false
                reset()
                include("armeabi-v7a")
                isUniversalApk = true
            }
        }

        assertTrue(android.splits.abi.isEnable)
        assertFalse(android.splits.abi.isUniversalApk)
        assertEquals(setOf("arm64-v8a", "x86_64"), android.splits.abiFilters.toSet())
    }
}
