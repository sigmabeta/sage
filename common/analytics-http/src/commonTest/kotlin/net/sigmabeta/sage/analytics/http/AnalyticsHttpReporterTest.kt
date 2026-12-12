package net.sigmabeta.sage.analytics.http

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.analytics.AnalyticsScreen
import net.sigmabeta.sage.analytics.NoopAnalytics
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.testing.RecordingHatchet
import net.sigmabeta.sage.testing.single
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class AnalyticsHttpReporterTest {
    private val fileSystem = FakeFileSystem()
    private val queuePath = "/data/telemetry/queue.jsonl".toPath()
    private val hatchet = RecordingHatchet()
    private var engineCalls = 0

    /** A client whose engine counts its calls and answers 200. */
    private fun countingClient() = HttpClient(
        MockEngine {
            engineCalls++
            respond("", HttpStatusCode.OK)
        },
    )

    private var consentThrows = false
    private var clockThrows = false

    private val clock = object : Clock {
        override fun now(): Instant {
            check(!clockThrows) { "clock unavailable" }
            return Instant.fromEpochSeconds(1_700_000_000)
        }
    }

    private fun config(endpoint: String) = AnalyticsHttpConfig(
        endpoint = endpoint,
        token = "secret",
        installId = "install-1",
        serviceName = "demo",
        appInfo = AppInfo(
            isDebug = false,
            versionName = "1.0",
            versionCode = 1,
            buildTimeMs = null,
            buildBranch = "main",
        ),
        consent = { if (consentThrows) error("settings unavailable") else true },
    )

    private fun TestScope.reporter(endpoint: String, client: HttpClient) = AnalyticsHttpReporter.create(
        config = config(endpoint),
        httpClient = client,
        fileSystem = fileSystem,
        queuePath = queuePath,
        scope = backgroundScope,
        dispatchers = SageDispatchers.single(StandardTestDispatcher(testScheduler)),
        hatchet = hatchet,
        clock = clock,
    )

    @Test
    fun `a blank endpoint gives a no-op reporter that touches no file and sends nothing`() = runTest {
        listOf("", "  ").forEach { endpoint ->
            val reporter = reporter(endpoint, countingClient())

            reporter.start()
            reporter.sink.record(TelemetryEvent("x"))
            reporter.analytics.logScreenView(SageAction.InitNoArgs, AnalyticsScreen.HUD)
            testScheduler.advanceUntilIdle()

            assertIs<NoopAnalytics>(reporter.analytics)
            assertTrue(fileSystem.allPaths.isEmpty(), fileSystem.allPaths.toString())
        }
        assertEquals(0, engineCalls)
    }

    @Test
    fun `construction does no I-O`() = runTest {
        reporter("https://collector.example/v1/logs", countingClient())
        testScheduler.advanceUntilIdle()

        assertTrue(fileSystem.allPaths.isEmpty(), fileSystem.allPaths.toString())
        assertEquals(0, engineCalls)
    }

    @Test
    fun `sends recorded events to the endpoint once started`() = runTest {
        val received = CompletableDeferred<Pair<String?, String>>()
        val client = HttpClient(
            MockEngine { request ->
                val body = request.body.toByteArray().decodeToString()
                received.complete(request.headers[HttpHeaders.Authorization] to body)
                respond("", HttpStatusCode.OK)
            },
        )
        val reporter = reporter("https://collector.example/v1/logs", client)
        assertFalse(reporter.analytics is NoopAnalytics)

        reporter.analytics.logScreenView(SageAction.InitNoArgs, AnalyticsScreen.SETTINGS)
        reporter.sink.record(TelemetryEvent("app.custom"))
        reporter.start()
        val (authorization, body) = received.await()

        assertEquals("Bearer secret", authorization)
        assertTrue(body.contains("\"sage.screen_view\""), body)
        assertTrue(body.contains("\"app.custom\""), body)
        assertTrue(body.contains("\"service.instance.id\""), body)
    }

    @Test
    fun `a throwing consent check or clock never reaches the caller, and later events are sent`() = runTest {
        val received = CompletableDeferred<String>()
        val client = HttpClient(
            MockEngine { request ->
                received.complete(request.body.toByteArray().decodeToString())
                respond("", HttpStatusCode.OK)
            },
        )
        val reporter = reporter("https://collector.example/v1/logs", client)

        consentThrows = true
        reporter.sink.record(TelemetryEvent("during-consent-failure"))
        reporter.analytics.logAutoRefresh()
        consentThrows = false
        clockThrows = true
        reporter.sink.record(TelemetryEvent("during-clock-failure"))
        clockThrows = false
        reporter.sink.record(TelemetryEvent("later"))
        reporter.start()
        val body = received.await()

        assertTrue(backgroundScope.isActive)
        assertTrue(body.contains("\"later\""), body)
        assertFalse(body.contains("during-"), body)
        assertFalse(body.contains("sage.auto_refresh"), body)
    }
}
