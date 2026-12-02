import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SageSettingsPluginTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `an app gets the SAGE catalog and typesafe project accessors`() {
        app()
        write(
            "build.gradle.kts",
            """
            println("catalog=" + libs.versions.fixture.get())
            println("accessor=" + projects.core.path)
            """,
        )

        val output = run("help").output

        assertContains(output, "catalog=1.2.3")
        assertContains(output, "accessor=:core")
    }

    @Test
    fun `libraries come from Google and Maven Central, then from the repositories the app adds`() {
        app(
            """
            dependencyResolutionManagement { repositories { maven { url = uri("https://repo.example.com/") } } }
            gradle.settingsEvaluated {
                println("libraries=" + dependencyResolutionManagement.repositories
                    .filterIsInstance<MavenArtifactRepository>().map { it.url.host })
            }
            """,
        )

        assertContains(run("help").output, "libraries=[dl.google.com, repo.maven.apache.org, repo.example.com]")
    }

    @Test
    fun `a repository declared in a project fails the build`() {
        app()
        write("core/build.gradle.kts", "repositories { mavenCentral() }")

        val output = runner("help").buildAndFail().output

        assertContains(output, "was added by build file")
    }

    @Test
    fun `plugins come from Google, then Maven Central, then the plugin portal last`() {
        app(PRINT_PLUGIN_REPOSITORIES)

        assertContains(run("help").output, "plugins=[dl.google.com, repo.maven.apache.org, plugins.gradle.org]")
    }

    @Test
    fun `an app that lists its plugin repositories keeps exactly its own`() {
        app(
            PRINT_PLUGIN_REPOSITORIES,
            pluginManagement = """pluginManagement { repositories { google(); maven { url = uri("https://repo.example.com/") } } }""",
        )

        assertContains(run("help").output, "plugins=[dl.google.com, repo.example.com]")
    }

    @Test
    fun `local properties are copied to the submodule so its Android modules find the SDK`() {
        app()
        write("local.properties", "sdk.dir=/sdk")

        run("help")

        assertEquals("sdk.dir=/sdk", read("sage/local.properties"))
    }

    @Test
    fun `local properties the submodule already has are never overwritten`() {
        app()
        write("local.properties", "sdk.dir=/sdk")
        write("sage/local.properties", "sdk.dir=/other-sdk")

        run("help")

        assertEquals("sdk.dir=/other-sdk", read("sage/local.properties"))
    }

    @Test
    fun `an app without local properties builds and gets no copy`() {
        app()

        run("help")

        assertFalse(File(folder.root, "sage/local.properties").exists())
    }

    @Test
    fun `the copy is there before the settings script includes the submodule's build`() {
        app("""println("copied=" + file("sage/local.properties").exists())""")
        write("local.properties", "sdk.dir=/sdk")

        assertContains(run("help").output, "copied=true")
    }

    @Test
    fun `copying local properties does not cost the next build its configuration cache entry`() {
        app()
        write("local.properties", "sdk.dir=/sdk")

        run("help", "--configuration-cache")
        val second = run("help", "--configuration-cache").output

        assertContains(second, "Reusing configuration cache.")
        assertEquals("sdk.dir=/sdk", read("sage/local.properties"))
    }

    @Test
    fun `a missing copy is restored even when the configuration cache is reused`() {
        app()
        write("local.properties", "sdk.dir=/sdk")
        run("help", "--configuration-cache")
        File(folder.root, "sage/local.properties").delete()

        val output = run("help", "--configuration-cache").output

        assertContains(output, "Reusing configuration cache.")
        assertEquals("sdk.dir=/sdk", read("sage/local.properties"))
    }

    /** A minimal app: SAGE's catalog in its submodule directory, one module and the settings plugin. */
    private fun app(settings: String = "", pluginManagement: String = "") {
        write("sage/gradle/libs.versions.toml", "[versions]\nfixture = \"1.2.3\"\n")
        write("settings.gradle.kts", pluginManagement + "\n" + SETTINGS + settings.trimIndent())
        write("core/build.gradle.kts", "")
    }

    private fun write(path: String, text: String) {
        File(folder.root, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent())
    }

    private fun read(path: String) = File(folder.root, path).readText()

    private fun run(vararg arguments: String, environment: Map<String, String> = emptyMap()): BuildResult =
        runner(*arguments, environment = environment).build()

    private fun runner(vararg arguments: String, environment: Map<String, String> = emptyMap()): GradleRunner =
        GradleRunner.create()
            .withProjectDir(folder.root)
            .withPluginClasspath()
            // The build that runs these tests may itself run on CI.
            .withEnvironment(System.getenv() - "CI" - "GRADLE_CACHE_USER" - "GRADLE_CACHE_PASSWORD" + environment)
            .withArguments(*arguments, "--stacktrace")

    private companion object {
        val SETTINGS = """
            plugins {
                id("sage.settings")
            }
            rootProject.name = "app"
            include(":core")

        """.trimIndent() + "\n"

        const val PRINT_PLUGIN_REPOSITORIES = """
            gradle.settingsEvaluated {
                println("plugins=" + pluginManagement.repositories
                    .filterIsInstance<MavenArtifactRepository>().map { it.url.host })
            }
            """
    }
}
