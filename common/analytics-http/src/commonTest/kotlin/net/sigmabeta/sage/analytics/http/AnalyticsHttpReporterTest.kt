@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.analytics.http

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.isActive
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.analytics.AnalyticsScreen
import net.sigmabeta.sage.analytics.NoopAnalytics
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.logging.Severity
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
    private var consentCancels = false
    private var clockThrows = false

    private val clock = object : Clock {
        override fun now(): Instant {
            check(!clockThrows) { "clock unavailable" }
            return Instant.fromEpochSeconds(1_700_000_000)
        }
    }

    private fun config(
        endpoint: String,
        resourceAttributes: Map<String, TelemetryValue> = emptyMap(),
    ) = AnalyticsHttpConfig(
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
        consent = {
            if (consentCancels) throw CancellationException("app job cancelled")
            if (consentThrows) error("settings unavailable")
            true
        },
        resourceAttributes = resourceAttributes,
    )

    private fun TestScope.reporter(
        endpoint: String,
        client: HttpClient,
        resourceAttributes: Map<String, TelemetryValue> = emptyMap(),
    ) = AnalyticsHttpReporter.create(
        config = config(endpoint, resourceAttributes),
        httpClient = client,
        fileSystem = fileSystem,
        queuePath = queuePath,
        scope = backgroundScope,
        dispatchers = SageDispatchers.single(StandardTestDispatcher(testScheduler)),
        hatchet = hatchet,
        clock = clock,
        // Backoff on virtual time, like the triggers; a real clock would hold every retry for 30 s.
        timeSource = testScheduler.timeSource,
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
    fun `flush sends an event before the next interval and does nothing before start`() = runTest {
        // Answers on the test's virtual time.
        val client = HttpClient(MockEngine) {
            engine {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler {
                    engineCalls++
                    respond("", HttpStatusCode.OK)
                }
            }
        }
        val reporter = reporter("https://collector.example/v1/logs", client)
        reporter.sink.record(TelemetryEvent("early"))
        reporter.flush()
        advanceTimeBy(1.seconds)
        assertEquals(0, engineCalls)
        reporter.start()
        advanceTimeBy(1.seconds)
        assertEquals(1, engineCalls)

        reporter.sink.record(TelemetryEvent("urgent"))
        reporter.flush()
        advanceTimeBy(1.seconds)

        assertEquals(2, engineCalls)
    }

    @Test
    fun `every event carries the app's resource attributes`() = runTest {
        val received = CompletableDeferred<String>()
        val client = HttpClient(
            MockEngine { request ->
                received.complete(request.body.toByteArray().decodeToString())
                respond("", HttpStatusCode.OK)
            },
        )
        val reporter = reporter(
            endpoint = "https://collector.example/v1/logs",
            client = client,
            resourceAttributes = linkedMapOf(
                "session.id" to TelemetryValue.Text("session-1"),
                "device.model" to TelemetryValue.Text("pixel"),
            ),
        )

        reporter.analytics.logScreenView(SageAction.InitNoArgs, AnalyticsScreen.SETTINGS)
        reporter.sink.record(TelemetryEvent("app.custom"))
        reporter.start()
        val resourceLogs = Json.parseToJsonElement(received.await()).jsonObject.getValue("resourceLogs").jsonArray

        assertEquals(1, resourceLogs.size)
        val log = resourceLogs[0].jsonObject
        val attributes = log.getValue("resource").jsonObject.getValue("attributes").jsonArray.associateBy {
            it.jsonObject.getValue("key").jsonPrimitive.content
        }
        fun textAttribute(key: String): String = attributes.getValue(key).jsonObject
            .getValue("value").jsonObject.getValue("stringValue").jsonPrimitive.content
        assertEquals("session-1", textAttribute("session.id"))
        assertEquals("pixel", textAttribute("device.model"))
        val names = log.getValue("scopeLogs").jsonArray[0].jsonObject.getValue("logRecords").jsonArray
            .map { it.jsonObject.getValue("eventName").jsonPrimitive.content }
        assertEquals(listOf("sage.screen_view", "app.custom"), names)
    }

    @Test
    fun `a colliding resource attribute key is ignored with one warning naming it and no value`() = runTest {
        reporter(
            endpoint = "https://collector.example/v1/logs",
            client = countingClient(),
            resourceAttributes = linkedMapOf(
                "service.name" to TelemetryValue.Text("not-sent"),
                "session.id" to TelemetryValue.Text("session-1"),
            ),
        )

        assertEquals(
            listOf("resourceAttributes keys ignored because the reporter sets them already: service.name"),
            hatchet.messagesAt(Severity.WARN),
        )
        assertFalse(hatchet.formatted.any { it.contains("not-sent") }, hatchet.formatted.toString())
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

    @Test
    fun `a cancellation thrown by the engine doesn't stop later flushes`() = runTest(timeout = 20.seconds) {
        var calls = 0
        val secondRequest = CompletableDeferred<Unit>()
        val client = HttpClient(
            MockEngine {
                calls++
                if (calls == 1) throw CancellationException("engine")
                secondRequest.complete(Unit)
                respond("", HttpStatusCode.OK)
            },
        )
        val reporter = reporter("https://collector.example/v1/logs", client)
        reporter.sink.record(TelemetryEvent("a"))

        reporter.start()
        // Virtual time runs the backoff and the next interval at once; the wait is for the engine's
        // real thread. If the triggers died, nothing sends and the test times out.
        secondRequest.await()

        assertTrue(backgroundScope.isActive)
    }

    @Test
    fun `a cancellation thrown by app code never reaches the caller of the sink`() = runTest {
        consentCancels = true

        reporter("https://collector.example/v1/logs", countingClient()).sink.record(TelemetryEvent("a"))

        assertEquals(0, engineCalls)
    }
}
