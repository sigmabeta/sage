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
        assertEquals("an-app-1.2.3-arm64-v8a.apk", releaseApkFileName("an-app", "1.2.3", "arm64-v8a"))
        assertEquals("an-app-1.2.3-x86_64.apk", releaseApkFileName("an-app", "1.2.3", "x86_64"))
    }

    @Test
    fun `the universal APK is named universal`() {
        assertEquals("an-app-3.1.0.0-universal.apk", releaseApkFileName("an-app", "3.1.0.0", UNIVERSAL_ABI_LABEL))
    }

    @Test
    fun `the R8 mapping is gzipped and named by the same version`() {
        assertEquals("an-app-1.2.3-mapping.txt.gz", releaseMappingFileName("an-app", "1.2.3"))
    }

    @Test
    fun `a nightly adds the word nightly before the date in the APK and mapping names`() {
        fun nightlyApk(abi: String) = releaseApkFileName("an-app", "261211", abi, nightly = true)

        assertEquals("an-app-nightly-261211-arm64-v8a.apk", nightlyApk("arm64-v8a"))
        assertEquals("an-app-nightly-261211-universal.apk", nightlyApk(UNIVERSAL_ABI_LABEL))
        assertEquals("an-app-nightly-261211-mapping.txt.gz", releaseMappingFileName("an-app", "261211", true))
    }

    @Test
    fun `a dev build and a release keep the plain name`() {
        assertEquals("an-app-0.0.0-dev-universal.apk", releaseApkFileName("an-app", "0.0.0-dev", UNIVERSAL_ABI_LABEL))
        assertEquals("an-app-1.2.3-mapping.txt.gz", releaseMappingFileName("an-app", "1.2.3", nightly = false))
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
