@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.crash

import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.createGraphFactory
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.di.AppScope
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.HatchetError
import net.sigmabeta.sage.logging.RecentErrors
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.telemetry.InstallIdStore
import net.sigmabeta.sage.telemetry.StoredTelemetryConsentBindings
import net.sigmabeta.sage.telemetry.TelemetryBindings
import net.sigmabeta.sage.telemetry.TelemetryConsent
import net.sigmabeta.sage.telemetry.TelemetryDevice
import net.sigmabeta.sage.telemetry.TelemetryEndpoint
import net.sigmabeta.sage.telemetry.TelemetryPlatform
import net.sigmabeta.sage.telemetry.TelemetryReporter
import net.sigmabeta.sage.telemetry.TelemetrySession
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.RecordingHatchet
import net.sigmabeta.sage.testing.single
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** What a server's or a UI app's graph supplies itself. */
@BindingContainer
object SampleBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun provideHatchet(): Hatchet = RecordingHatchet(
        RecentErrors().apply { add(HatchetError(100L, tag = "Importer", thread = "io", message = SECRET_TEXT)) },
    )

    @Provides
    @SingleIn(AppScope::class)
    @Suppress("LongParameterList")
    fun provideReporter(
        session: TelemetrySession,
        installIdStore: InstallIdStore,
        consent: TelemetryConsent,
        appInfo: AppInfo,
        client: HttpClient,
        scope: CoroutineScope,
        dispatchers: SageDispatchers,
        hatchet: Hatchet,
    ): TelemetryReporter = TelemetryReporter(
        serviceName = "sage-sample",
        endpoint = TelemetryEndpoint(url = "https://collector.example.com/v1/logs", token = ""),
        device = TelemetryDevice(TelemetryPlatform.SERVER, osVersion = "", modelIdentifier = "", abi = ""),
        session = session,
        installIdStore = installIdStore,
        consent = consent,
        appInfo = appInfo,
        httpClient = { client },
        fileSystem = FakeFileSystem(),
        queuePath = "/queue.jsonl".toPath(),
        scope = scope,
        dispatchers = dispatchers,
        hatchet = hatchet,
    )
}

@SingleIn(AppScope::class)
@DependencyGraph(
    AppScope::class,
    bindingContainers = [
        TelemetryBindings::class,
        StoredTelemetryConsentBindings::class,
        CrashBindings::class,
        SampleBindings::class,
    ],
)
interface CrashGraph {
    val crashReporter: CrashReporter
    val crashReportStore: CrashReportStore
    val drain: CrashTelemetryDrain
    val telemetryReporter: TelemetryReporter

    @DependencyGraph.Factory
    interface Factory {
        fun create(
            @Provides directory: CrashDirectory,
            @Provides storage: Storage,
            @Provides client: HttpClient,
            @Provides scope: CoroutineScope,
            @Provides dispatchers: SageDispatchers,
            @Provides appInfo: AppInfo,
        ): CrashGraph
    }
}

/** From the thrown exception to the encoded request, wired by an app graph. */
class CrashRequestTest {
    private lateinit var crashDir: File
    private var originalHandler: Thread.UncaughtExceptionHandler? = null
    private val bodies = mutableListOf<String>()

    @BeforeTest
    fun setUp() {
        crashDir = Files.createTempDirectory("crash-request-test").toFile()
        originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> }
    }

    @AfterTest
    fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(originalHandler)
        crashDir.deleteRecursively()
    }

    @Test
    fun `a crash is sent at the next launch with none of its text and its file is untouched`() = runTest {
        launchApp(FakeStorage()).crashReporter.install()
        val handler = assertNotNull(Thread.getDefaultUncaughtExceptionHandler())
        handler.uncaughtException(Thread("importer-1"), secretCrash())
        val report = crashDir.listFiles().orEmpty().single()
        val stored = report.readText()
        assertTrue("Secret Title" in stored, "the report on the device keeps the message")

        val nextLaunch = launchApp(FakeStorage(mapOf("telemetry.crash.reported_through_ms" to "0")))
        nextLaunch.telemetryReporter.start()
        backgroundScope.launch { nextLaunch.drain.run() }
        advanceTimeBy(5.minutes)

        val body = bodies.single()
        val nanos = report.name.removeSurrounding("crash-", ".json") + "000000"
        assertTrue(CRASH_RECORD.replace("<time>", nanos) in body, body)
        assertFalse("Secret" in body, body)
        assertFalse("alice" in body, body)
        assertEquals(stored, crashDir.listFiles().orEmpty().single().readText())
    }

    @Test
    fun `a crash from a dev build is not sent by a later release build`() = runTest {
        val storage = FakeStorage()
        val dev = launchApp(storage, versionName = "0.0.0-dev")
        dev.crashReporter.install()
        assertFalse(dev.telemetryReporter.telemetry.isReporting)
        dev.telemetryReporter.start()
        backgroundScope.launch { dev.drain.run() }
        runCurrent()
        val handler = assertNotNull(Thread.getDefaultUncaughtExceptionHandler())
        handler.uncaughtException(Thread("reader"), secretCrash())
        assertEquals(1, crashDir.listFiles().orEmpty().size)

        val release = launchApp(storage)
        release.telemetryReporter.start()
        backgroundScope.launch { release.drain.run() }
        advanceTimeBy(5.minutes)

        assertEquals(emptyList(), bodies)
    }

    @Test
    fun `a report from before the structural stack is sent without its text`() = runTest {
        File(crashDir, "crash-12345.json").writeText(CRASH_12345_JSON)
        val graph = launchApp(FakeStorage(mapOf("telemetry.crash.reported_through_ms" to "0")))

        graph.telemetryReporter.start()
        backgroundScope.launch { graph.drain.run() }
        advanceTimeBy(5.minutes)

        val body = bodies.single()
        val stack = """"java.lang.IllegalStateException\n\tat com.example.app.Importer.run(Importer.kt:42)""""
        assertTrue(stack in body, body)
        assertFalse("kaboom" in body, body)
        assertFalse("load failed" in body, body)
    }

    @Test
    fun `a stored opt-out sends nothing`() = runTest {
        File(crashDir, "crash-12345.json").writeText(CRASH_12345_JSON)
        val graph = launchApp(
            FakeStorage(
                mapOf("telemetry.crash.reported_through_ms" to "0", "setting.telemetry.enabled" to "false"),
            ),
        )

        graph.telemetryReporter.start()
        backgroundScope.launch { graph.drain.run() }
        advanceTimeBy(5.minutes)

        assertEquals(emptyList(), bodies)
    }

    @Test
    fun `a graph has one of each`() = runTest {
        val graph = launchApp(FakeStorage())

        assertSame(graph.crashReporter, graph.crashReporter)
        assertSame(graph.crashReportStore, graph.crashReportStore)
        assertSame(graph.drain, graph.drain)
    }

    private fun TestScope.launchApp(storage: Storage, versionName: String = "1.2.3"): CrashGraph {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val client = HttpClient(MockEngine) {
            engine {
                dispatcher = testDispatcher
                addHandler { request ->
                    bodies += request.body.toByteArray().decodeToString()
                    respond("", HttpStatusCode.OK)
                }
            }
        }
        return createGraphFactory<CrashGraph.Factory>().create(
            directory = CrashDirectory(crashDir),
            storage = storage,
            client = client,
            scope = backgroundScope,
            dispatchers = SageDispatchers.single(testDispatcher),
            appInfo = AppInfo(
                isDebug = false,
                versionName = versionName,
                versionCode = 7,
                buildTimeMs = null,
                buildBranch = "main",
            ),
        )
    }

    private fun secretCrash(): Throwable {
        val cause = IOException(
            listOf(SECRET_TEXT, "Caused by: Secret", "\tat com.example.Secret.title(Secret.kt:1)").joinToString("\n"),
        )
        cause.stackTrace = arrayOf(StackTraceElement("com.example.app.Reader", "read", "Reader.kt", 42))
        val closing = IllegalArgumentException("Secret Title")
        closing.stackTrace = emptyArray()
        return IllegalStateException(SECRET_TEXT, cause).apply {
            stackTrace = arrayOf(StackTraceElement("com.example.app.Importer", "run", "Importer.kt", 7))
            addSuppressed(closing)
        }
    }

    private companion object {
        // The whole record, as collectors and dashboards already read it.
        val CRASH_RECORD = """
            {"timeUnixNano":"<time>","severityNumber":9,"severityText":"INFO","eventName":"crash",
            "body":{"stringValue":"crash"},
            "attributes":[{"key":"event.name","value":{"stringValue":"crash"}},
            {"key":"exception_class","value":{"stringValue":"java.lang.IllegalStateException"}},
            {"key":"thread","value":{"stringValue":"importer-1"}},
            {"key":"stack","value":{"stringValue":"java.lang.IllegalStateException
            \n\tat com.example.app.Importer.run(Importer.kt:7)
            \n\tSuppressed: java.lang.IllegalArgumentException
            \nCaused by: java.io.IOException
            \n\tat com.example.app.Reader.read(Reader.kt:42)"}},
            {"key":"recent_errors","value":{"stringValue":"Importer"}}]}
        """.trimIndent().replace("\n", "")
    }
}

private const val SECRET_TEXT = "Failed to load Secret Title from /home/alice/01 Secret Title.txt " +
    "(content://com.android.externalstorage.documents/tree/primary%3ASecret) for alice@example.org"
