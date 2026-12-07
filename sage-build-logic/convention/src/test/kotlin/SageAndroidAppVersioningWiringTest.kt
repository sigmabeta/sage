import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ApplicationVariant
import io.github.reactivecircus.appversioning.tasks.GenerateAppVersionInfo
import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersioning
import net.sigmabeta.sage.plugins.versioning.TestRepos
import net.sigmabeta.sage.plugins.versioning.VersionInputs
import net.sigmabeta.sage.plugins.versioning.calculateVersionCode
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.internal.tasks.TaskExecutionOutcome
import org.gradle.internal.operations.BuildOperationContext
import org.gradle.internal.operations.BuildOperationDescriptor
import org.gradle.internal.operations.BuildOperationRunner
import org.gradle.internal.operations.RunnableBuildOperation
import org.gradle.workers.WorkerExecutor
import java.io.File
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `sage.android.app` wired into a real, evaluated Android application project, with the app-versioning plugin's task
 * run for real: in a normal clone, in linked worktrees, and without git.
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

    /** An application module rooted at [dir], evaluated so the variants and the plugin's tasks exist. */
    private fun app(dir: File, gitInit: Boolean = false): App {
        File(dir, "local.properties").writeText("sdk.dir=${androidSdk().path}\n")
        File(dir, "src/main").mkdirs()
        val project = sageTestProjectIn(dir, gitInit, "sage.android.app")
        project.extensions.getByType(ApplicationExtension::class.java).namespace = "com.example.wiring"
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

    private fun assertDebugKeepsTheFallback(app: App) {
        assertFalse("generateAppVersionInfoForDebug" in app.project.tasks.names, "debug is not versioned from the tag")
        val debug = app.variants.getValue("debug").outputs.single()
        assertEquals(1, debug.versionCode.get())
        assertEquals("0.1.0", debug.versionName.get())
    }

    private fun assertReleaseIsTagged(app: App, tag: String, commits: Int) {
        val expected = standardCode(tag, commits) to "$tag.$commits"
        assertEquals(expected, app.runReleaseTask(), "the plugin's task")
        val release = app.variants.getValue("release").outputs.single()
        assertEquals(expected, release.versionCode.get() to release.versionName.get(), "the release variant")
    }

    @Test
    fun `in a clone the plugin keeps its own git files and versions the release from the tag`() {
        val main = repos.tagged("2.1.0", commitsAfter = 3)
        val app = app(main)

        assertEquals(File(main, ".git/refs").canonicalFile, app.releaseTask.gitRefsDirectory.get().asFile.canonicalFile)
        assertReleaseIsTagged(app, "2.1.0", 3)
        assertDebugKeepsTheFallback(app)
    }

    @Test
    fun `in a branch worktree the release gets the tagged code and name, and debug keeps the fallback`() {
        val main = repos.tagged("2.1.0", commitsAfter = 3)
        val linked = repos.worktree(main, branch = "feature")
        val app = app(linked)

        assertEquals(File(main, ".git/refs").canonicalFile, app.releaseTask.gitRefsDirectory.get().asFile)
        assertEquals(repos.gitDir(linked).resolve("HEAD"), app.releaseTask.gitHead.get().asFile)
        assertReleaseIsTagged(app, "2.1.0", 3)
        assertDebugKeepsTheFallback(app)
    }

    @Test
    fun `in a detached worktree a pre-release tag versions the release the same way`() {
        val main = repos.tagged("3.0.0-beta02", commitsAfter = 2)
        val app = app(repos.worktree(main))

        assertReleaseIsTagged(app, "3.0.0-beta02", 2)
    }

    @Test
    fun `a release whose task found no tag fails when its version is read`() {
        val main = repos.tempDir().also { repos.git(it, "init", "-q"); repos.commit(it, "untagged") }
        val app = app(repos.worktree(main))

        assertEquals(0 to "", app.runReleaseTask())
        val failure = assertFailsWith<Exception> { app.variants.getValue("release").outputs.single().versionCode.get() }
        val message = generateSequence<Throwable>(failure) { it.cause }.joinToString(" | ") { it.message.orEmpty() }
        assertTrue("no git tag is reachable from HEAD" in message, message)
    }

    @Test
    fun `without git the release task fails with a message that says so`() {
        val app = app(repos.tempDir())

        val failure = assertFailsWith<GradleException> { app.runReleaseTask() }
        assertTrue("has no .git" in failure.message.orEmpty() && "git clone" in failure.message.orEmpty(), failure.message)
        assertDebugKeepsTheFallback(app)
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
}
