import org.gradle.testkit.runner.GradleRunner
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Every server here is local: no test can publish a Build Scan or reach a real cache. */
class SageSettingsExtensionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = RecordingServer()
    private val other = RecordingServer()

    @AfterTest
    fun stopServer() {
        server.close()
        other.close()
    }

    @Test
    fun `a local build reads the remote cache anonymously and never pushes`() {
        remoteCacheApp()

        build(PASSWORD)

        assertOnlyRead()
        assertEquals(setOf(null), server.requests.map { it.credentials }.toSet())
    }

    @Test
    fun `CI without the write password only reads`() {
        remoteCacheApp()

        build(CI)

        assertOnlyRead()
    }

    @Test
    fun `CI with the write password pushes as the default user`() {
        remoteCacheApp()

        build(CI + PASSWORD)

        assertEquals(listOf("ci:$SECRET"), pushes())
    }

    @Test
    fun `a blank user name counts as unset`() {
        remoteCacheApp()

        build(CI + PASSWORD + ("GRADLE_CACHE_USER" to " "))

        assertEquals(listOf("ci:$SECRET"), pushes())
    }

    @Test
    fun `CI pushes as the user it names`() {
        remoteCacheApp()

        build(CI + PASSWORD + ("GRADLE_CACHE_USER" to "writer"))

        assertEquals(listOf("writer:$SECRET"), pushes())
    }

    @Test
    fun `the write password is not logged even in a debug build`() {
        remoteCacheApp()

        val output = build(CI + PASSWORD, "--debug")

        assertEquals(1, pushes().size)
        assertFalse(SECRET in output)
        assertFalse(Base64.getEncoder().encodeToString("ci:$SECRET".toByteArray()) in output)
    }

    @Test
    fun `an app that names no remote cache has none`() {
        app("""println("remote=" + buildCache.remote)""")

        val output = build(CI + PASSWORD)

        assertTrue("remote=null" in output)
    }

    @Test
    fun `GRADLE_CACHE_URL turns the remote cache on without a call, read-only locally`() {
        configuredCacheApp()

        build(PASSWORD + url(server))

        assertTrue(server.requests.isNotEmpty())
        assertOnlyRead()
        assertEquals(setOf(null), server.requests.map { it.credentials }.toSet())
    }

    @Test
    fun `the sage buildCache url property turns the remote cache on without a call`() {
        configuredCacheApp()
        write("gradle.properties", "sage.buildCache.url=${server.url}")

        build(CI)

        assertTrue(server.requests.isNotEmpty())
        assertOnlyRead()
    }

    @Test
    fun `a configured cache follows the same push rules on CI`() {
        configuredCacheApp()

        build(CI + PASSWORD + url(server) + ("GRADLE_CACHE_USER" to "writer"))

        assertEquals(listOf("writer:$SECRET"), pushes())
    }

    @Test
    fun `the variable wins over the property`() {
        configuredCacheApp()
        write("gradle.properties", "sage.buildCache.url=${other.url}")

        build(url(server))

        assertTrue(server.requests.isNotEmpty())
        assertTrue(other.requests.isEmpty())
    }

    @Test
    fun `a blank variable counts as unset and the property applies`() {
        configuredCacheApp()
        write("gradle.properties", "sage.buildCache.url=${server.url}")

        build(mapOf("GRADLE_CACHE_URL" to " "))

        assertTrue(server.requests.isNotEmpty())
    }

    @Test
    fun `a configured URL wins over the one passed to remoteBuildCache`() {
        app(
            """
            sageSettings { remoteBuildCache("${other.url}") }
            buildCache { remote<HttpBuildCache> { isAllowInsecureProtocol = true } }
            """,
            imports = "import org.gradle.caching.http.HttpBuildCache",
        )

        build(CI + PASSWORD + url(server))

        assertEquals(listOf("ci:$SECRET"), pushes())
        assertTrue(other.requests.isEmpty())
    }

    @Test
    fun `the configured URL wins over the call when it comes from the property too`() {
        app(
            """
            sageSettings { remoteBuildCache("${other.url}") }
            buildCache { remote<HttpBuildCache> { isAllowInsecureProtocol = true } }
            """,
            imports = "import org.gradle.caching.http.HttpBuildCache",
        )
        write("gradle.properties", "sage.buildCache.url=${server.url}")

        build()

        assertTrue(server.requests.isNotEmpty())
        assertTrue(other.requests.isEmpty())
    }

    @Test
    fun `an app that opts in publishes its Build Scan on CI`() {
        buildScanApp(optIn = true)

        build(CI)

        assertTrue(published())
    }

    @Test
    fun `an app that opts in publishes nothing from a local build`() {
        buildScanApp(optIn = true)

        build()

        assertFalse(published())
    }

    @Test
    fun `a local build of an app that opts in publishes nothing when it fails`() {
        buildScanApp(optIn = true)
        write("build.gradle.kts", """tasks.register("make") { doLast { error("broken") } }""")

        runner(emptyMap()).buildAndFail()

        assertFalse(published())
    }

    @Test
    fun `an app that does not opt in has no Develocity on CI`() {
        buildScanApp(optIn = false)

        val output = build(CI)

        assertTrue("develocity=null" in output)
        assertFalse(published())
    }

    @Test
    fun `an app that opts in still reuses the configuration cache`() {
        buildScanApp(optIn = true)

        build(emptyMap(), "--configuration-cache")
        val second = build(emptyMap(), "--configuration-cache")

        assertTrue("Reusing configuration cache." in second)
    }

    /** Develocity also asks the server for access before it knows whether to publish; that carries no build data. */
    private fun published() = server.requests.any { it.path.startsWith("/scans/publish/") }

    private fun assertOnlyRead() = assertEquals(setOf("GET"), server.requests.map { it.method }.toSet())

    private fun pushes() = server.requests.filter { it.method == "PUT" }.map { it.credentials }

    private fun remoteCacheApp() = app(
        """
        sageSettings { remoteBuildCache("${server.url}") }
        buildCache { remote<HttpBuildCache> { isAllowInsecureProtocol = true } }
        """,
        imports = "import org.gradle.caching.http.HttpBuildCache",
    )

    /** An app that names no cache itself; the test servers speak plain HTTP. */
    private fun configuredCacheApp() = app(
        "buildCache { remote<HttpBuildCache> { isAllowInsecureProtocol = true } }",
        imports = "import org.gradle.caching.http.HttpBuildCache",
    )

    private fun url(server: RecordingServer) = mapOf("GRADLE_CACHE_URL" to server.url)

    /** Sends any scan to the local server; the rest of the Develocity configuration is the plugin's. */
    private fun buildScanApp(optIn: Boolean) = app(
        """
        ${if (optIn) "sageSettings { publishBuildScansOnCi() }" else ""}
        val develocity = extensions.findByName("develocity") as DevelocityConfiguration?
        println("develocity=" + develocity)
        develocity?.apply {
            server = "${server.url}"
            allowUntrustedServer = true
            buildScan.uploadInBackground = false
        }
        """,
        imports = "import com.gradle.develocity.agent.gradle.DevelocityConfiguration",
    )

    /** An app whose `make` task is cacheable. */
    private fun app(settings: String, imports: String = "") {
        write("sage/gradle/libs.versions.toml", "[versions]\nfixture = \"1.2.3\"\n")
        write(
            "settings.gradle.kts",
            """
            $imports
            plugins {
                id("sage.settings")
            }
            rootProject.name = "app"
            buildCache { local { isEnabled = false } }
            """.trimIndent() + "\n" + settings.trimIndent(),
        )
        write(
            "build.gradle.kts",
            """
            @CacheableTask
            abstract class Make : DefaultTask() {
                @get:OutputFile abstract val out: RegularFileProperty
                @TaskAction fun make() = out.get().asFile.writeText("made")
            }
            tasks.register<Make>("make") { out = layout.buildDirectory.file("made") }
            """,
        )
    }

    private fun write(path: String, text: String) {
        File(folder.root, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent())
    }

    private fun build(environment: Map<String, String> = emptyMap(), vararg arguments: String): String =
        runner(environment, *arguments).build().output

    private fun runner(environment: Map<String, String>, vararg arguments: String): GradleRunner =
        GradleRunner.create()
            .withProjectDir(folder.root)
            .withPluginClasspath()
            // The build that runs these tests may itself run on CI.
            .withEnvironment(System.getenv() - "CI" - "GRADLE_CACHE_URL" - "GRADLE_CACHE_USER" - "GRADLE_CACHE_PASSWORD" + environment)
            .withArguments("make", "--build-cache", "--stacktrace", *arguments)

    private companion object {
        const val SECRET = "write-password"
        val CI = mapOf("CI" to "true")
        val PASSWORD = mapOf("GRADLE_CACHE_PASSWORD" to SECRET)
    }
}
