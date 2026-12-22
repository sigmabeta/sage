@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.telemetry

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.analytics.AnalyticsScreen
import net.sigmabeta.sage.analytics.NoopAnalytics
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import net.sigmabeta.sage.testing.RecordingHatchet
import net.sigmabeta.sage.testing.single
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class TelemetryReporterTest {
    private val fileSystem = FakeFileSystem()
    private val queuePath = "/data/telemetry/queue.jsonl".toPath()
    private val storage = FakeStorage(mapOf("telemetry.install_id" to "install-under-test"))
    private var clientsMade = 0
    private var engineCalls = 0
    private var refuseConnections = false

    // One entry per accepted request: the Authorization header and the body.
    private val received = Channel<Pair<String?, String>>(Channel.UNLIMITED)

    private fun TestScope.client(): HttpClient {
        clientsMade++
        return HttpClient(MockEngine) {
            engine {
                // Requests run on the test's virtual time too.
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { request ->
                    engineCalls++
                    if (refuseConnections) error("Connection refused")
                    received.send(
                        request.headers[HttpHeaders.Authorization] to request.body.toByteArray().decodeToString(),
                    )
                    respond("", HttpStatusCode.OK)
                }
            }
        }
    }

    private fun TestScope.reporter(
        endpoint: TelemetryEndpoint = CONFIGURED,
        consent: TelemetryConsent = FakeTelemetryConsent(initial = true),
        platform: TelemetryPlatform = TelemetryPlatform.DESKTOP,
        hatchet: Hatchet = RecordingHatchet(),
    ) = TelemetryReporter(
        serviceName = "sage-sample",
        endpoint = endpoint,
        device = TelemetryDevice(platform, osVersion = "Linux 6.8", modelIdentifier = "", abi = "aarch64"),
        session = TelemetrySession(id = "session-under-test"),
        installIdStore = InstallIdStore(storage),
        consent = consent,
        appInfo = AppInfo(
            isDebug = false,
            versionName = "1.2.3",
            versionCode = 10203,
            buildTimeMs = null,
            buildBranch = "main",
        ),
        httpClient = { client() },
        fileSystem = fileSystem,
        queuePath = queuePath,
        scope = backgroundScope,
        dispatchers = SageDispatchers.single(StandardTestDispatcher(testScheduler)),
        hatchet = hatchet,
    )

    @Test
    fun `a blank endpoint touches no file and makes no client or request`() = runTest {
        listOf(TelemetryEndpoint(url = "", token = ""), TelemetryEndpoint(url = "  ", token = "write-token")).forEach {
            val reporter = reporter(it)

            reporter.start()
            reporter.telemetry.recordScreenView(Home)
            advanceTimeBy(5.minutes)

            assertIs<NoopAnalytics>(reporter.analytics)
            assertTrue(fileSystem.allPaths.isEmpty(), fileSystem.allPaths.toString())
        }
        assertEquals(0, clientsMade)
        assertEquals(0, engineCalls)
    }

    @Test
    fun `app_open goes out in the pinned wire format`() = runTest {
        reporter().start()
        val (authorization, body) = received.receive()

        assertEquals("Bearer write-token", authorization)
        assertEquals(APP_OPEN_REQUEST, body.replace(TIMESTAMP, "\"timeUnixNano\":\"0\""))
    }

    @Test
    fun `starting twice records one app_open`() = runTest {
        val reporter = reporter()

        reporter.start()
        reporter.start()
        advanceTimeBy(5.minutes)

        assertEquals(listOf("app_open"), eventsSent())
    }

    @Test
    fun `a server sends its errors and never app_open`() = runTest {
        val reporter = reporter(consent = AlwaysOnTelemetryConsent, platform = TelemetryPlatform.SERVER)

        reporter.start()
        advanceTimeBy(5.minutes)
        assertEquals(0, engineCalls)

        reporter.telemetry.recordError("Importer")
        advanceTimeBy(5.minutes)
        assertEquals(listOf("error"), eventsSent())
    }

    @Test
    fun `a screen shown before the reporter is up is still sent`() = runTest {
        val reporter = reporter()

        reporter.telemetry.recordScreenView(Home)
        reporter.start()
        advanceTimeBy(5.minutes)

        assertEquals(listOf("screen_view", "app_open"), eventsSent())
    }

    @Test
    fun `with consent off nothing is recorded or sent`() = runTest {
        val reporter = reporter(consent = FakeTelemetryConsent(initial = false))

        reporter.telemetry.recordScreenView(Home)
        reporter.start()
        advanceTimeBy(5.minutes)

        assertEquals(0, engineCalls)
        assertTrue(fileSystem.allPaths.none { it.name == "queue.jsonl" }, fileSystem.allPaths.toString())
    }

    @Test
    fun `app_open waits for the stored consent to load`() = runTest {
        val loading = LateStorage(storage)
        reporter(consent = StorageTelemetryConsent(loading, backgroundScope)).start()
        advanceTimeBy(5.minutes)
        assertEquals(0, engineCalls)

        loading.loaded.complete(Unit)
        advanceTimeBy(5.minutes)

        assertEquals(listOf("app_open"), eventsSent())
    }

    @Test
    fun `an opt-out stored by an earlier version sends no app_open once it loads`() = runTest {
        storage.saveString("setting.telemetry.enabled", "false")
        val loading = LateStorage(storage)
        reporter(consent = StorageTelemetryConsent(loading, backgroundScope)).start()

        loading.loaded.complete(Unit)
        advanceTimeBy(5.minutes)

        assertEquals(0, engineCalls)
    }

    @Test
    fun `the reporter's own failures go to the unforwarded logger and never become Events`() = runTest {
        val forwarding = RecordingHatchet()
        val local = RecordingHatchet()
        val hatchet = object : TelemetryForwardingHatchet, Hatchet by forwarding {
            override val unforwarded: Hatchet = local
        }
        refuseConnections = true

        reporter(hatchet = hatchet).start()
        advanceTimeBy(5.minutes)

        assertTrue(local.entries.any { "Connection refused" in it.message }, local.entries.toString())
        assertEquals(emptyList(), forwarding.entries)
        // The unsent batch is still queued: app_open and nothing about the failure.
        assertEquals(listOf("app_open"), eventNames(fileSystem.read(queuePath) { readUtf8() }))
    }

    @Test
    fun `analytics sends no error text and no screen argument`() = runTest {
        val reporter = reporter()
        reporter.start()
        advanceTimeBy(1.minutes)
        eventsSent()

        reporter.analytics.logError("loadSongs", "Could not open Secret Title", IllegalStateException("Secret Title"))
        reporter.analytics.logScreenView(SageAction.InitWithString("Secret query"), AnalyticsScreen.SEARCH)
        advanceTimeBy(5.minutes)

        val bodies = bodiesSent()
        assertEquals(listOf("error", "sage.screen_view"), bodies.flatMap(::eventNames))
        assertTrue(bodies.any { "\"loadSongs\"" in it }, bodies.toString())
        assertFalse(bodies.any { "Secret" in it }, bodies.toString())
    }

    private fun bodiesSent(): List<String> = generateSequence { received.tryReceive().getOrNull()?.second }.toList()

    private fun eventsSent(): List<String> = bodiesSent().flatMap(::eventNames)

    private fun eventNames(body: String): List<String> =
        EVENT_NAME.findAll(body).map { it.groupValues[1] }.toList()

    /** [delegate], whose strings can't be read until [loaded] completes: a slow first storage read. */
    private class LateStorage(private val delegate: Storage) : Storage by delegate {
        val loaded = CompletableDeferred<Unit>()

        override fun savedStringFlow(key: String): Flow<String?> = flow {
            loaded.await()
            emitAll(delegate.savedStringFlow(key))
        }
    }

    private data object Home

    private companion object {
        val CONFIGURED = TelemetryEndpoint(url = "https://collector.example.com/v1/logs", token = "write-token")
        val TIMESTAMP = Regex("\"timeUnixNano\":\"\\d+\"")
        val EVENT_NAME = Regex("\"eventName\":\"([^\"]+)\"")

        // The whole request, as collectors and dashboards already read it.
        val APP_OPEN_REQUEST = """
            {"resourceLogs":[{"resource":{"attributes":[
            {"key":"service.name","value":{"stringValue":"sage-sample"}},
            {"key":"service.version","value":{"stringValue":"1.2.3"}},
            {"key":"service.instance.id","value":{"stringValue":"install-under-test"}},
            {"key":"deployment.environment.name","value":{"stringValue":"release"}},
            {"key":"deployment.environment","value":{"stringValue":"release"}},
            {"key":"sage.version_code","value":{"intValue":"10203"}},
            {"key":"sage.build_branch","value":{"stringValue":"main"}},
            {"key":"session.id","value":{"stringValue":"session-under-test"}},
            {"key":"app.platform","value":{"stringValue":"desktop"}},
            {"key":"os.version","value":{"stringValue":"Linux 6.8"}},
            {"key":"device.model.identifier","value":{"stringValue":"unknown"}},
            {"key":"device.abi","value":{"stringValue":"aarch64"}},
            {"key":"telemetry.schema_version","value":{"intValue":"1"}}
            ]},"scopeLogs":[{"scope":{"name":"net.sigmabeta.sage.analytics.http"},"logRecords":[
            {"timeUnixNano":"0","severityNumber":9,"severityText":"INFO","eventName":"app_open",
            "body":{"stringValue":"app_open"},
            "attributes":[{"key":"event.name","value":{"stringValue":"app_open"}}]}
            ]}]}]}
        """.trimIndent().replace("\n", "")
    }
}
