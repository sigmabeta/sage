import com.android.build.api.variant.FilterConfiguration
import net.sigmabeta.sage.plugins.components.RELEASE_APK_PREFIX_PROPERTY
import net.sigmabeta.sage.plugins.components.UNIVERSAL_ABI_LABEL
import net.sigmabeta.sage.plugins.components.collectReleaseApksTaskName
import net.sigmabeta.sage.plugins.components.releaseApkFileName
import net.sigmabeta.sage.plugins.components.releaseMappingFileName
import kotlin.test.Test
import kotlin.test.assertEquals

class ReleaseApkNamesTest {
    @Test
    fun `an ABI split APK is named by version and ABI`() {
        assertEquals("chipbox-3.1.0-beta02.4-arm64-v8a.apk", releaseApkFileName("chipbox", "3.1.0-beta02.4", "arm64-v8a"))
        assertEquals("chipbox-3.1.0-beta02.4-x86_64.apk", releaseApkFileName("chipbox", "3.1.0-beta02.4", "x86_64"))
    }

    @Test
    fun `the universal APK is named universal`() {
        assertEquals("an-app-3.1.0.0-universal.apk", releaseApkFileName("an-app", "3.1.0.0", UNIVERSAL_ABI_LABEL))
    }

    @Test
    fun `the R8 mapping is gzipped and named by the same version`() {
        assertEquals("chipbox-3.1.0-beta02.4-mapping.txt.gz", releaseMappingFileName("chipbox", "3.1.0-beta02.4"))
    }

    @Test
    fun `the task is named after the release variant`() {
        assertEquals("collectReleaseApks", collectReleaseApksTaskName("release"))
        assertEquals("collectFreeReleaseApks", collectReleaseApksTaskName("freeRelease"))
    }

    @Test
    fun `the prefix property is the documented one`() {
        assertEquals("sage.releaseApk.prefix", RELEASE_APK_PREFIX_PROPERTY)
    }

    @Test
    fun `an ABI filter names the APK, and its absence means universal`() {
        assertEquals("arm64-v8a", labelOf(FilterConfiguration.FilterType.ABI to "arm64-v8a"))
        assertEquals(UNIVERSAL_ABI_LABEL, labelOf())
        assertEquals(UNIVERSAL_ABI_LABEL, labelOf(FilterConfiguration.FilterType.DENSITY to "xxhdpi"))
    }

    private fun labelOf(vararg filters: Pair<FilterConfiguration.FilterType, String>): String {
        val apk = object : com.android.build.api.variant.BuiltArtifact {
            override val outputFile = "app-release.apk"
            override val path = java.nio.file.Path.of(outputFile)
            override val versionCode: Int? = null
            override val versionName: String? = null
            override val outputType = com.android.build.api.variant.VariantOutputConfiguration.OutputType.SINGLE
            override val filters = filters.map { (type, value) ->
                object : FilterConfiguration {
                    override val filterType = type
                    override val identifier = value
                }
            }
        }
        return net.sigmabeta.sage.plugins.components.releaseApkAbiLabel(apk)
    }
}
