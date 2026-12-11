import com.android.build.api.dsl.ApplicationExtension
import io.github.reactivecircus.appversioning.AppVersioningExtension
import io.github.reactivecircus.appversioning.GitTag
import io.github.reactivecircus.appversioning.VariantInfo
import io.github.reactivecircus.appversioning.tasks.GenerateAppVersionInfo
import net.sigmabeta.sage.plugins.versioning.APP_VERSIONING_PLUGIN_ID
import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersioning
import net.sigmabeta.sage.plugins.versioning.RELEASE_TAG_GLOB
import net.sigmabeta.sage.plugins.versioning.StandardVersionCode
import net.sigmabeta.sage.plugins.versioning.StandardVersionName
import net.sigmabeta.sage.plugins.versioning.VersionInputs
import net.sigmabeta.sage.plugins.versioning.calculateVersionCode
import net.sigmabeta.sage.plugins.versioning.checkReleaseVersionCode
import net.sigmabeta.sage.plugins.versioning.generateTaskName
import org.gradle.api.Project
import org.gradle.api.provider.Property
import java.io.ByteArrayOutputStream
import java.io.ObjectOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SageAndroidAppVersioningTest {
    private fun Project.appVersioning() = extensions.getByType(AppVersioningExtension::class.java)

    /** The plugin keeps the lambdas in internal properties; read them the way its own task does. */
    private fun AppVersioningExtension.customizer(kind: String): Any? {
        val getter = javaClass.methods.single { it.name == "getKotlinVersion${kind}Customizer\$app_versioning" }
        return (getter.invoke(this) as Property<*>).orNull
    }

    private val tag = GitTag("3.0.1", 0, "abc1234")
    private val release = VariantInfo("release", "", "release")

    @Test
    fun `an application module gets the app-versioning plugin without declaring it`() {
        val project = sageTestProject("sage.android.app")

        assertTrue(project.pluginManager.hasPlugin(APP_VERSIONING_PLUGIN_ID))
    }

    @Test
    fun `only release builds are versioned from the tag, with the standard Android layout and the bare tag as name`() {
        val versioning = sageTestProject("sage.android.app").appVersioning()

        assertEquals(true, versioning.releaseBuildOnly.get())
        val code = assertIs<StandardVersionCode>(versioning.customizer("Code"))
        val name = assertIs<StandardVersionName>(versioning.customizer("Name"))
        val project = sageTestProject()
        assertEquals(
            calculateVersionCode(AppVersioning.standardLayout(AppPlatform.Android), VersionInputs("3.0.1", 0, env = System::getenv)).value,
            code(tag, project.providers, release),
        )
        assertEquals("3.0.1", name(tag, project.providers, release))
    }

    @Test
    fun `the plugin reads only X Y Z tags, so the rolling nightly tag is never a release's`() {
        assertEquals(RELEASE_TAG_GLOB, sageTestProject("sage.android.app").appVersioning().tagFilter.get())
    }

    @Test
    fun `a release's code and name fail on a tag that is not strict X Y Z, or with commits after it`() {
        val providers = sageTestProject().providers
        val code = StandardVersionCode(AppPlatform.Android)
        val name = StandardVersionName()

        for (gitTag in listOf(GitTag("3.0.1-beta02", 0, "abc1234"), GitTag("3.0", 0, "abc1234"))) {
            val failure = assertFailsWith<IllegalArgumentException> { code(gitTag, providers, release) }
            assertTrue("of the form X.Y.Z" in failure.message.orEmpty(), failure.message)
            assertFailsWith<IllegalArgumentException> { name(gitTag, providers, release) }
        }
        val past = GitTag("3.0.1", 2, "abc1234")
        val failure = assertFailsWith<IllegalArgumentException> { name(past, providers, release) }
        assertTrue("2 commit(s) after tag '3.0.1'" in failure.message.orEmpty(), failure.message)
        assertFailsWith<IllegalArgumentException> { code(past, providers, release) }
    }

    @Test
    fun `an Android release still fails on a code the layout cannot pack`() {
        val providers = sageTestProject().providers

        assertFailsWith<IllegalArgumentException> {
            StandardVersionCode(AppPlatform.Android)(GitTag("3.0.0", 100, "abc1234"), providers, release)
        }
        assertFailsWith<IllegalArgumentException> {
            StandardVersionCode(AppPlatform.Android)(GitTag("3.0.0-preview1", 0, "abc1234"), providers, release)
        }
    }

    @Test
    fun `defaultConfig carries the synthetic version, code 1 and name 0 0 0-dev`() {
        val android = sageTestProject("sage.android.app").extensions.getByType(ApplicationExtension::class.java)

        assertEquals(1, android.defaultConfig.versionCode)
        assertEquals("0.0.0-dev", android.defaultConfig.versionName)
    }

    @Test
    fun `the compose application plugin brings the same versioning`() {
        val project = sageTestProject("sage.compose.android.app")

        assertIs<StandardVersionCode>(project.appVersioning().customizer("Code"))
    }

    @Test
    fun `an app that also applies the plugin itself gets the one instance, still configured`() {
        val project = sageTestProject("sage.android.app", APP_VERSIONING_PLUGIN_ID)

        assertEquals(1, project.extensions.extensionsSchema.elements.count { it.name == "appVersioning" })
        assertIs<StandardVersionCode>(project.appVersioning().customizer("Code"))
    }

    @Test
    fun `an app's own appVersioning block overrides the convention property by property`() {
        // What an app script does: the plugin block (convention, then the plugin again by id), then its own block.
        val project = sageTestProject("sage.android.app", APP_VERSIONING_PLUGIN_ID)
        val custom: (GitTag, org.gradle.api.provider.ProviderFactory, VariantInfo) -> Int = { _, _, _ -> 42 }
        project.appVersioning().apply {
            releaseBuildOnly.set(false)
            overrideVersionCode(custom)
        }

        val versioning = project.appVersioning()
        assertEquals(false, versioning.releaseBuildOnly.get())
        assertEquals(custom, versioning.customizer("Code"))
        assertIs<StandardVersionName>(versioning.customizer("Name"))
    }

    @Test
    fun `an app can still override the debug fallback`() {
        val android = sageTestProject("sage.android.app").extensions.getByType(ApplicationExtension::class.java)

        android.defaultConfig.versionCode = 5
        android.defaultConfig.versionName = "5.0"

        assertEquals(5, android.defaultConfig.versionCode)
        assertEquals("5.0", android.defaultConfig.versionName)
    }

    @Test
    fun `a release whose code is the plugin's no-tag fallback fails and says why`() {
        val message = assertFailsWith<IllegalStateException> { checkReleaseVersionCode(0, "release") }.message.orEmpty()

        assertTrue("release" in message && "no git tag" in message && "fetch-depth: 0" in message, message)
        assertEquals(301321317, checkReleaseVersionCode(301321317, "release"))
    }

    @Test
    fun `the check finds the task the plugin registers for the variant`() {
        assertEquals("generateAppVersionInfoForRelease", generateTaskName("release"))
        assertEquals("generateAppVersionInfoForFreeRelease", generateTaskName("freeRelease"))
    }

    @Test
    fun `the branch variables are inputs of the generate task, so a build on another branch never reuses its code`() {
        val project = sageTestProject("sage.android.app")
        val task = project.tasks.register("generateAppVersionInfoForRelease", GenerateAppVersionInfo::class.java).get()

        assertEquals(
            setOf("branchVariable.SAGE_BRANCH", "branchVariable.GITHUB_REF_NAME"),
            task.inputs.properties.keys.filter { it.startsWith("branchVariable.") }.toSet(),
        )
    }

    @Test
    fun `the standard customizers serialize, so the configuration cache can store them`() {
        ObjectOutputStream(ByteArrayOutputStream()).use { out ->
            out.writeObject(StandardVersionCode(AppPlatform.Android))
            out.writeObject(StandardVersionName())
        }
    }
}
