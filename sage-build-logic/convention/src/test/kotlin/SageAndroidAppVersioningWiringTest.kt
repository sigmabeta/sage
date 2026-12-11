import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ApplicationVariant
import io.github.reactivecircus.appversioning.AppVersioningExtension
import io.github.reactivecircus.appversioning.GitTag
import io.github.reactivecircus.appversioning.VariantInfo
import io.github.reactivecircus.appversioning.tasks.GenerateAppVersionInfo
import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersion
import net.sigmabeta.sage.plugins.versioning.AppVersioning
import net.sigmabeta.sage.plugins.versioning.TestRepos
import net.sigmabeta.sage.plugins.versioning.VersionInputs
import net.sigmabeta.sage.plugins.versioning.calculateVersionCode
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.tasks.TaskExecutionOutcome
import org.gradle.api.provider.ProviderFactory
import org.gradle.internal.operations.BuildOperationContext
import org.gradle.internal.operations.BuildOperationDescriptor
import org.gradle.internal.operations.BuildOperationRunner
import org.gradle.internal.operations.RunnableBuildOperation
import org.gradle.workers.WorkerExecutor
import java.io.File
import java.io.Serializable
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `sage.android.app` wired into a real, evaluated Android application project, with the app-versioning plugin's task
 * run for real: in a normal clone, in linked worktrees, and without git; in a dev build (the synthetic version), a
 * nightly (`sage.versioning.nightly`) and a release (`sage.versioning.release=true`).
 */
class SageAndroidAppVersioningWiringTest {
    private val repos = TestRepos()

    private class App(val project: Project, val variants: Map<String, ApplicationVariant>) {
        val releaseTask: GenerateAppVersionInfo
            get() = project.tasks.getByName("generateAppVersionInfoForRelease") as GenerateAppVersionInfo

        /**
         * Runs the plugin's task the way Gradle would: its actions (the plugin's git-file check, then the worker it
         * submits), inside a build operation as the worker API needs, waiting for the worker. Returns code and name.
         */
        fun runReleaseTask(): Pair<Int, String> {
            val services = (project as ProjectInternal).services
            // Gradle creates a task's output directories before it runs.
            listOf(releaseTask.versionCodeFile, releaseTask.versionNameFile).forEach { it.get().asFile.parentFile.mkdirs() }
            services.get(BuildOperationRunner::class.java).run(
                object : RunnableBuildOperation {
                    override fun run(context: BuildOperationContext) {
                        releaseTask.actions.forEach { it.execute(releaseTask) }
                        services.get(WorkerExecutor::class.java).await()
                    }

                    override fun description(): BuildOperationDescriptor.Builder =
                        BuildOperationDescriptor.displayName(releaseTask.path)
                },
            )
            // Gradle marks a task done once it has run; only then may the variant read what it wrote.
            (releaseTask as TaskInternal).state.setOutcome(TaskExecutionOutcome.EXECUTED)
            return releaseTask.versionCodeFile.get().asFile.readText().trim().toInt() to
                releaseTask.versionNameFile.get().asFile.readText().trim()
        }
    }

    /**
     * An application module rooted at [dir], evaluated so the variants and the plugin's tasks exist. [gradleProperties]
     * go into its `gradle.properties`; [appVersioning] runs as the module's own `appVersioning { }` block would.
     */
    private fun app(
        dir: File,
        gitInit: Boolean = false,
        gradleProperties: String = "",
        appVersioning: AppVersioningExtension.() -> Unit = {},
    ): App {
        File(dir, "local.properties").writeText("sdk.dir=${androidSdk().path}\n")
        if (gradleProperties.isNotEmpty()) File(dir, "gradle.properties").writeText(gradleProperties)
        File(dir, "src/main").mkdirs()
        val project = sageTestProjectIn(dir, gitInit, "sage.android.app")
        project.extensions.getByType(ApplicationExtension::class.java).namespace = "com.example.wiring"
        project.extensions.getByType(AppVersioningExtension::class.java).appVersioning()
        val variants = mutableMapOf<String, ApplicationVariant>()
        project.extensions.getByType(ApplicationAndroidComponentsExtension::class.java).onVariants { variants[it.name] = it }
        (project as ProjectInternal).evaluate()
        return App(project, variants)
    }

    private fun androidSdk(): File {
        val fromEnv = listOf("ANDROID_HOME", "ANDROID_SDK_ROOT").firstNotNullOfOrNull { System.getenv(it)?.takeIf(String::isNotBlank) }
        if (fromEnv != null) return File(fromEnv)
        // SAGE's own local.properties, relative to this test's working directory (the convention project).
        val properties = Properties().apply { File("../../local.properties").reader().use(::load) }
        return File(checkNotNull(properties.getProperty("sdk.dir")) { "No Android SDK: set ANDROID_HOME or sdk.dir" })
    }

    private fun standardCode(tag: String, commits: Int) =
        calculateVersionCode(AppVersioning.standardLayout(AppPlatform.Android), VersionInputs(tag, commits, env = System::getenv)).value

    private fun assertDebugIsSynthetic(app: App) {
        assertFalse("generateAppVersionInfoForDebug" in app.project.tasks.names, "debug is not versioned from the tag")
        val debug = app.variants.getValue("debug").outputs.single()
        assertEquals(1, debug.versionCode.get())
        assertEquals("0.0.0-dev", debug.versionName.get())
    }

    private fun assertReleaseIsTagged(app: App, tag: String) {
        val expected = standardCode(tag, 0) to tag
        assertEquals(expected, app.runReleaseTask(), "the plugin's task")
        val release = app.variants.getValue("release").outputs.single()
        assertEquals(expected, release.versionCode.get() to release.versionName.get(), "the release variant")
    }

    /** The release variant has the synthetic version without the plugin's task having run (it reads no git). */
    private fun assertReleaseIsSynthetic(app: App) {
        val release = app.variants.getValue("release").outputs.single()
        assertEquals(1 to "0.0.0-dev", release.versionCode.get() to release.versionName.get())
        assertFalse(app.releaseTask.state.executed, "the plugin's task did not run")
    }

    @Test
    fun `in a clone the plugin keeps its own git files and, with the release switch, versions the release from the tag`() {
        val main = repos.tagged("2.1.0")
        val app = app(main, gradleProperties = RELEASE_ON)

        assertEquals(File(main, ".git/refs").canonicalFile, app.releaseTask.gitRefsDirectory.get().asFile.canonicalFile)
        assertReleaseIsTagged(app, "2.1.0")
        assertDebugIsSynthetic(app)
    }

    @Test
    fun `in a branch worktree the release gets the tagged code and name, and debug the synthetic version`() {
        val main = repos.tagged("2.1.0")
        val linked = repos.worktree(main, branch = "feature")
        val app = app(linked, gradleProperties = RELEASE_ON)

        assertEquals(File(main, ".git/refs").canonicalFile, app.releaseTask.gitRefsDirectory.get().asFile)
        assertEquals(repos.gitDir(linked).resolve("HEAD"), app.releaseTask.gitHead.get().asFile)
        assertReleaseIsTagged(app, "2.1.0")
        assertDebugIsSynthetic(app)
    }

    @Test
    fun `in a detached worktree the release is versioned the same way`() {
        val main = repos.tagged("3.0.0")
        val app = app(repos.worktree(main), gradleProperties = RELEASE_ON)

        assertReleaseIsTagged(app, "3.0.0")
    }

    @Test
    fun `a release on a commit tagged both X Y Z and nightly reads X Y Z`() {
        val main = repos.tagged("2.1.0")
        repos.git(main, "tag", "nightly")

        assertReleaseIsTagged(app(main, gradleProperties = RELEASE_ON), "2.1.0")
    }

    @Test
    fun `a release past its tag, or on a pre-release tag, fails when the plugin's task runs`() {
        val past = app(repos.tagged("2.1.0", commitsAfter = 3), gradleProperties = RELEASE_ON)
        val pastFailure = assertFailsWith<Exception> { past.runReleaseTask() }
        assertTrue("3 commit(s) after tag '2.1.0'" in messages(pastFailure), messages(pastFailure))

        val beta = app(repos.tagged("3.0.0-beta02"), gradleProperties = RELEASE_ON)
        val betaFailure = assertFailsWith<Exception> { beta.runReleaseTask() }
        assertTrue("'3.0.0-beta02'" in messages(betaFailure) && "X.Y.Z" in messages(betaFailure), messages(betaFailure))
    }

    @Test
    fun `a nightly versions release variants by its date, with nightly appended to their applicationId only`() {
        val app = app(repos.tagged("2.1.0", commitsAfter = 3), gradleProperties = "sage.versioning.nightly=261210\n")

        val release = app.variants.getValue("release")
        assertEquals(2612101 to "261210", release.outputs.single().let { it.versionCode.get() to it.versionName.get() })
        assertEquals("com.example.wiring.nightly", release.applicationId.get())
        assertFalse(app.releaseTask.state.executed, "a nightly reads no git")
        assertFalse("guardReleaseVersionForRelease" in app.project.tasks.names, "a nightly ships no synthetic version")

        assertDebugIsSynthetic(app)
        assertEquals("com.example.wiring", app.variants.getValue("debug").applicationId.get())
    }

    @Test
    fun `a nightly needs no git`() {
        val app = app(repos.tempDir(), gradleProperties = "sage.versioning.nightly=261210\n")

        assertEquals("261210", app.variants.getValue("release").outputs.single().versionName.get())
    }

    @Test
    fun `a dev build and a release keep the applicationId`() {
        assertEquals("com.example.wiring", app(repos.tagged("2.1.0")).variants.getValue("release").applicationId.get())
        assertEquals(
            "com.example.wiring",
            app(repos.tagged("2.1.0"), gradleProperties = RELEASE_ON).variants.getValue("release").applicationId.get(),
        )
    }

    @Test
    fun `with the release switch, a release whose task found no tag fails when its version is read`() {
        val main = repos.tempDir().also { repos.git(it, "init", "-q"); repos.commit(it, "untagged") }
        val app = app(repos.worktree(main), gradleProperties = RELEASE_ON)

        assertEquals(0 to "", app.runReleaseTask())
        val failure = assertFailsWith<Exception> { app.variants.getValue("release").outputs.single().versionCode.get() }
        val message = generateSequence<Throwable>(failure) { it.cause }.joinToString(" | ") { it.message.orEmpty() }
        assertTrue("no git tag is reachable from HEAD" in message, message)
    }

    @Test
    fun `without git the release task fails with a message that says so`() {
        val app = app(repos.tempDir(), gradleProperties = RELEASE_ON)

        val failure = assertFailsWith<GradleException> { app.runReleaseTask() }
        assertTrue("has no .git" in failure.message.orEmpty() && "git clone" in failure.message.orEmpty(), failure.message)
        assertDebugIsSynthetic(app)
    }

    @Test
    fun `by default a tagged release gets the synthetic version`() {
        val app = app(repos.tagged("2.1.0", commitsAfter = 3))

        assertReleaseIsSynthetic(app)
        assertDebugIsSynthetic(app)
        assertTrue("guardReleaseVersionForRelease" in app.project.tasks.names, "the tag guard is registered")
    }

    @Test
    fun `by default a release with no tag, or no git, gets the synthetic version instead of failing`() {
        val untagged = repos.tempDir().also { repos.git(it, "init", "-q"); repos.commit(it, "untagged") }

        assertReleaseIsSynthetic(app(untagged))
        assertReleaseIsSynthetic(app(repos.tempDir()))
    }

    @Test
    fun `a release property other than true is off`() {
        val app = app(repos.tagged("2.1.0", commitsAfter = 3), gradleProperties = "sage.versioning.release=yes\n")

        assertReleaseIsSynthetic(app)
    }

    @Test
    fun `with the release switch there is no tag guard`() {
        val app = app(repos.tagged("2.1.0"), gradleProperties = RELEASE_ON)

        assertFalse("guardReleaseVersionForRelease" in app.project.tasks.names)
    }

    @Test
    fun `by default an app's own code and name customizers don't apply`() {
        val app = app(repos.tagged("2.1.0")) {
            overrideVersionCode { _, _, _ -> 42 }
            overrideVersionName { _, _, _ -> "custom" }
        }

        assertReleaseIsSynthetic(app)
    }

    @Test
    fun `with the release switch an app's own customizer overrides the convention property by property`() {
        val app = app(repos.tagged("2.1.0"), gradleProperties = RELEASE_ON) {
            overrideVersionCode(ConstantCode(42))
        }

        assertEquals(42 to "2.1.0", app.runReleaseTask())
        val release = app.variants.getValue("release").outputs.single()
        assertEquals(42 to "2.1.0", release.versionCode.get() to release.versionName.get())
    }

    @Test
    fun `by default an app that versions every variant from git still gets the synthetic version`() {
        val app = app(repos.tagged("2.1.0")) { releaseBuildOnly.set(false) }

        assertTrue("generateAppVersionInfoForDebug" in app.project.tasks.names)
        assertReleaseIsSynthetic(app)
        val debug = app.variants.getValue("debug").outputs.single()
        assertEquals(1 to "0.0.0-dev", debug.versionCode.get() to debug.versionName.get())
    }

    @Test
    fun `printAppVersion's Android version is the build's, the dev version in a dev build and the tag's in a release`() {
        fun androidVersion(app: App): AppVersion {
            app.project.pluginManager.apply("sage.app.versioning")
            return app.project.extensions.getByType(SageAppVersionExtension::class.java).forPlatform(AppPlatform.Android).get()
        }

        assertEquals(AppVersion.DEV, androidVersion(app(repos.tagged("2.1.0", commitsAfter = 3))))
        val release = androidVersion(app(repos.tagged("2.1.0"), gradleProperties = RELEASE_ON))
        assertEquals(AppVersion("2.1.0", standardCode("2.1.0", 0), "2.1.0"), release)
    }

    @Test
    fun `an app that sets the plugin's git root itself keeps its choice in a worktree`() {
        val main = repos.tagged("2.1.0")
        val dir = repos.worktree(main)
        File(dir, "local.properties").writeText("sdk.dir=${androidSdk().path}\n")
        val project = sageTestProjectIn(dir, false, "sage.android.app")
        project.extensions.getByType(ApplicationExtension::class.java).namespace = "com.example.wiring"
        project.extensions.getByType(io.github.reactivecircus.appversioning.AppVersioningExtension::class.java)
            .bareGitRepoDirectory.set(File(main, ".git"))
        (project as ProjectInternal).evaluate()

        val task = project.tasks.getByName("generateAppVersionInfoForRelease") as GenerateAppVersionInfo
        assertEquals(File(main, ".git/HEAD").canonicalFile, task.gitHead.get().asFile.canonicalFile)
    }

    private fun messages(failure: Throwable): String =
        generateSequence(failure) { it.cause }.joinToString(" | ") { it.message.orEmpty() }

    /** An app's own `overrideVersionCode`: a class, since the plugin's worker serializes it, which a lambda isn't. */
    class ConstantCode(private val code: Int) :
        (GitTag, ProviderFactory, VariantInfo) -> Int,
        Serializable {
        override fun invoke(
            gitTag: GitTag,
            providers: ProviderFactory,
            variant: VariantInfo,
        ): Int = code
    }

    private companion object {
        /** `gradle.properties` that turns the release switch on. */
        const val RELEASE_ON = "sage.versioning.release=true\n"
    }
}
