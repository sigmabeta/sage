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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreen
import net.sigmabeta.sage.analytics.NoopAnalytics
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.HatchetError
import net.sigmabeta.sage.logging.Severity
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
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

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
        versionName: String = "1.2.3",
        isDebug: Boolean = false,
        storage: Storage = this@TelemetryReporterTest.storage,
    ) = TelemetryReporter(
        serviceName = "sage-sample",
        endpoint = endpoint,
        device = TelemetryDevice(platform, osVersion = "Linux 6.8", modelIdentifier = "", abi = "aarch64"),
        session = TelemetrySession(id = "session-under-test"),
        installIdStore = InstallIdStore(storage),
        consent = consent,
        appInfo = AppInfo(
            isDebug = isDebug,
            versionName = versionName,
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
            reporter.telemetry.recordCrash(TelemetryCrash("Type", "main", "stack", emptyList()))
            advanceTimeBy(5.minutes)

            assertIs<NoopAnalytics>(reporter.analytics)
            assertFalse(reporter.telemetry.isReporting)
            assertTrue(fileSystem.allPaths.isEmpty(), fileSystem.allPaths.toString())
        }
        assertEquals(0, clientsMade)
        assertEquals(0, engineCalls)
    }

    @Test
    fun `only release and nightly versions report on every platform`() = runTest {
        val cases = listOf(
            "1.2.3" to true,
            "261210" to true,
            "0.0.0-dev" to false,
            "1.2" to false,
            "3.0.1-beta02" to false,
            "261332" to false,
        )
        cases.forEach { (versionName, reports) ->
            TelemetryPlatform.entries.forEach { platform ->
                fileSystem.deleteRecursively("/data".toPath())
                clientsMade = 0
                engineCalls = 0
                val local = RecordingHatchet()
                val reporter = reporter(
                    platform = platform,
                    versionName = versionName,
                    // The environment flag must not decide: a release marked debug still reports.
                    isDebug = reports,
                    hatchet = local,
                )

                assertEquals(reports, reporter.telemetry.isReporting, "$versionName on $platform")
                reporter.start()
                if (reports && platform == TelemetryPlatform.SERVER) reporter.telemetry.recordError("Importer")
                advanceTimeBy(5.minutes)

                if (reports) {
                    assertTrue(engineCalls > 0, "$versionName on $platform")
                    assertEquals(1, clientsMade, "$versionName on $platform")
                } else {
                    assertIs<NoopAnalytics>(reporter.analytics, "$versionName on $platform")
                    assertEquals(0, engineCalls, "$versionName on $platform")
                    assertEquals(0, clientsMade, "$versionName on $platform")
                    assertTrue(fileSystem.allPaths.isEmpty(), "$versionName on $platform: ${fileSystem.allPaths}")
                    assertEquals(1, local.messagesAt(Severity.INFO).size, "$versionName on $platform")
                }
            }
        }
    }

    @Test
    fun `a dev build with an endpoint logs once at INFO and creates no file on every platform`() = runTest {
        TelemetryPlatform.entries.forEach { platform ->
            fileSystem.deleteRecursively("/data".toPath())
            clientsMade = 0
            engineCalls = 0
            val local = RecordingHatchet()
            val reporter = reporter(platform = platform, versionName = "0.0.0-dev", hatchet = local)

            assertFalse(reporter.telemetry.isReporting)
            assertIs<NoopAnalytics>(reporter.analytics)
            reporter.start()
            reporter.start()
            reporter.telemetry.recordScreenView(Home)
            assertFalse(reporter.telemetry.recordError("Importer"))
            assertFalse(reporter.telemetry.recordCrash(TelemetryCrash("Type", "main", "stack", emptyList())))
            reporter.analytics.logError("load", "offline", IllegalStateException("offline"))
            advanceTimeBy(5.minutes)

            assertEquals(0, engineCalls, "$platform")
            assertEquals(0, clientsMade, "$platform")
            assertTrue(fileSystem.allPaths.isEmpty(), "$platform: ${fileSystem.allPaths}")
            val info = local.messagesAt(Severity.INFO)
            assertEquals(1, info.size, "$platform: ${local.formatted}")
            assertTrue("0.0.0-dev" in info.single(), info.single())
        }
    }

    @Test
    fun `a dev build leaves a queue from an earlier reporting build untouched, and a release sends it`() = runTest {
        val leftover = """{"resource":{},"logRecord":{"eventName":"app_open"}}""" + "\n"
        fileSystem.createDirectories(queuePath.parent!!)
        fileSystem.write(queuePath) { writeUtf8(leftover) }

        val dev = reporter(versionName = "0.0.0-dev")
        dev.start()
        advanceTimeBy(5.minutes)

        assertEquals(0, engineCalls)
        assertEquals(leftover, fileSystem.read(queuePath) { readUtf8() })

        reporter(versionName = "1.2.3").start()
        advanceTimeBy(5.minutes)
        assertTrue(engineCalls > 0)
        assertTrue("app_open" in bodiesSent().joinToString("\n"))
    }

    @Test
    fun `a dev build leaves the stored consent and install id untouched`() = runTest {
        val fresh = FakeStorage(mapOf("setting.telemetry.enabled" to "false"))
        val consent = StorageTelemetryConsent(fresh, backgroundScope, RecordingHatchet())

        val dev = reporter(
            consent = consent,
            versionName = "0.0.0-dev",
            storage = fresh,
        )
        dev.start()
        advanceTimeBy(5.minutes)

        assertEquals(0, engineCalls)
        assertNull(fresh.raw("telemetry.install_id"))
        assertEquals("false", fresh.raw("setting.telemetry.enabled"))
    }

    @Test
    fun `a blank endpoint logs once at INFO why nothing is sent`() = runTest {
        val local = RecordingHatchet()
        val reporter = reporter(endpoint = TelemetryEndpoint(url = "", token = ""), hatchet = local)

        reporter.start()
        reporter.start()
        advanceTimeBy(5.minutes)

        assertEquals(1, local.messagesAt(Severity.INFO).size, local.formatted.toString())
        assertTrue(local.messagesAt(Severity.DEBUG).isEmpty(), local.formatted.toString())
    }

    @Test
    fun `app_open goes out in the pinned wire format`() = runTest {
        val reporter = reporter()
        assertTrue(reporter.telemetry.isReporting)
        reporter.start()
        val (authorization, body) = received.receive()

        assertEquals("Bearer write-token", authorization)
        assertEquals(APP_OPEN_REQUEST, body.replace(TIMESTAMP, """"timeUnixNano":"0""""))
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
    fun `a screen shown with consent on but before the Install id is read is still sent`() = runTest {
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
        reporter(consent = StorageTelemetryConsent(loading, backgroundScope, RecordingHatchet())).start()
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
        reporter(consent = StorageTelemetryConsent(loading, backgroundScope, RecordingHatchet())).start()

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
    fun `a screen shown before the stored consent has loaded is dropped`() = runTest {
        val loading = LateStorage(storage)
        val reporter = reporter(consent = StorageTelemetryConsent(loading, backgroundScope, RecordingHatchet()))
        reporter.start()

        reporter.telemetry.recordScreenView(Home)
        loading.loaded.complete(Unit)
        advanceTimeBy(5.minutes)

        assertEquals(listOf("app_open"), eventsSent())
    }

    @Test
    fun `a queue left from before a stored opt-out is deleted without a request`() = runTest {
        storage.saveString("setting.telemetry.enabled", "false")
        fileSystem.createDirectories(queuePath.parent!!)
        fileSystem.write(queuePath) { writeUtf8("""{"resource":{},"logRecord":{"eventName":"app_open"}}""" + "\n") }

        reporter(consent = StorageTelemetryConsent(storage, backgroundScope, RecordingHatchet())).start()
        advanceTimeBy(5.minutes)

        assertEquals(0, engineCalls)
        assertFalse(fileSystem.exists(queuePath))
    }

    @Test
    fun `analytics records nothing while consent is off`() = runTest {
        val consent = FakeTelemetryConsent(initial = false)
        val reporter = reporter(consent = consent)
        reporter.start()
        advanceTimeBy(1.minutes)

        reporter.analytics.logError("loadSongs", "offline", IllegalStateException())
        advanceTimeBy(1.seconds)
        // Turned on again before the next flush, which would otherwise clear a wrongly recorded event.
        consent.setEnabled(true)
        advanceTimeBy(5.minutes)

        assertEquals(emptyList(), eventsSent())
    }

    @Test
    fun `no text of a browser crash is anywhere in the request, one before consent loads included`() = runTest {
        val loading = LateStorage(storage)
        val consent = StorageTelemetryConsent(loading, backgroundScope, RecordingHatchet())
        val reporter = reporter(consent = consent)
        val crashes = PendingCrashes()
        crashes.record(secretCrash(name = "TypeError"))
        reporter.start()
        backgroundScope.launch { crashes.attach(reporter.telemetry, consent) }
        advanceTimeBy(1.minutes)
        crashes.record(secretCrash(name = "Secret Title"))

        loading.loaded.complete(Unit)
        advanceTimeBy(5.minutes)

        val body = bodiesSent().joinToString("\n")
        assertEquals(listOf("app_open", "crash", "crash"), eventNames(body).sorted())
        assertFalse("Secret" in body, body)
        assertFalse("alice" in body, body)
        assertTrue(BROWSER_CRASH_ATTRIBUTES in body, body)
    }

    private fun secretCrash(name: String) = browserCrash(
        name = name,
        message = "$SECRET_TEXT\n    at Secret (https://alice.example.org/Secret.js:1:2)",
        stack = listOf(
            "TypeError: $SECRET_TEXT\n    at Secret (https://alice.example.org/Secret.js:1:2)",
            "    at open (https://app.example.org/Secret%20Title/app.js:12:345)",
            "    at https://app.example.org/search/Secret:1:2",
        ).joinToString("\n"),
        rejection = false,
        recentErrors = listOf(HatchetError(1L, "Importer", "js", SECRET_TEXT)),
    )

    @Test
    fun `a browser's crash is sent at once, with whatever else was waiting`() = runTest {
        val crash = TelemetryCrash("TypeError", "main", "", emptyList())
        val web = reporter(platform = TelemetryPlatform.WEB)
        web.start()
        advanceTimeBy(1.seconds)
        assertEquals(listOf("app_open"), eventsSent())

        web.telemetry.recordScreenView(Home)
        advanceTimeBy(1.seconds)
        assertEquals(emptyList(), eventsSent())
        web.telemetry.recordCrash(crash)
        advanceTimeBy(1.seconds)
        assertEquals(listOf("screen_view", "crash"), eventsSent())
    }

    @Test
    fun `a desktop's crash waits for the next flush`() = runTest {
        val desktop = reporter()
        desktop.start()
        advanceTimeBy(1.seconds)
        eventsSent()

        desktop.telemetry.recordCrash(TelemetryCrash("java.io.IOException", "main", "", emptyList()))
        advanceTimeBy(1.seconds)

        assertEquals(emptyList(), eventsSent())
    }

    @Test
    fun `an Event waits at most 5 seconds in a browser and 60 anywhere else`() = runTest {
        val waits = mapOf(
            TelemetryPlatform.WEB to 5.seconds,
            TelemetryPlatform.DESKTOP to 60.seconds,
            TelemetryPlatform.ANDROID to 60.seconds,
            TelemetryPlatform.SERVER to 60.seconds,
        )
        assertEquals(TelemetryPlatform.entries.toSet(), waits.keys)

        waits.forEach { (platform, wait) ->
            fileSystem.deleteRecursively("/data".toPath())
            val reporter = reporter(platform = platform)
            reporter.start()
            advanceTimeBy(1.seconds)
            eventsSent()

            reporter.telemetry.recordScreenView(Home)
            advanceTimeBy(wait - 2.seconds)
            assertEquals(emptyList(), eventsSent(), "$platform, a second early")
            advanceTimeBy(2.seconds)
            assertEquals(listOf("screen_view"), eventsSent(), "$platform")
        }
    }

    @Test
    fun `a browser with nothing to send makes no request`() = runTest {
        reporter(platform = TelemetryPlatform.WEB).start()
        advanceTimeBy(5.minutes)

        assertEquals(1, engineCalls, "app_open only")
    }

    @Test
    fun `a browser whose send failed waits for the backoff, not the next interval`() = runTest {
        refuseConnections = true
        reporter(platform = TelemetryPlatform.WEB).start()
        advanceTimeBy(1.minutes) // the backoff runs on the real clock, so all of these ticks fall inside it

        assertEquals(1, engineCalls)
    }

    @Test
    fun `an Event still queued when the user opts out is never sent`() = runTest {
        val consent = FakeTelemetryConsent(initial = true)
        val reporter = reporter(consent = consent)
        reporter.start()
        advanceTimeBy(1.seconds)
        assertEquals(listOf("app_open"), eventsSent())

        reporter.telemetry.recordScreenView(Home)
        advanceTimeBy(1.seconds)
        assertTrue(fileSystem.exists(queuePath))
        consent.setEnabled(false)
        advanceTimeBy(5.minutes)

        assertEquals(emptyList(), eventsSent())
        assertFalse(fileSystem.exists(queuePath))
    }

    @Test
    fun `a storage failure on start is logged and nothing is sent`() = runTest {
        val local = RecordingHatchet()
        val hatchet = object : TelemetryForwardingHatchet, Hatchet by RecordingHatchet() {
            override val unforwarded: Hatchet = local
        }
        storage.failReads = true

        reporter(hatchet = hatchet).start()
        advanceTimeBy(5.minutes)

        assertEquals(0, engineCalls)
        assertTrue("Telemetry start failed" in local.entries.single().message, local.entries.toString())
    }

    @Test
    fun `analytics sends no Event but an error`() = runTest {
        val sent = analyticsRecords {
            it.logScreenView(SageAction.InitWithString("Secret query"), AnalyticsScreen.SEARCH)
            it.logAction(SageAction.Resume, AnalyticsScreen.SEARCH)
            it.logEvent(SageEvent.NavigateBack(""))
            it.logAutoRefresh()
            it.logError("loadSongs", "Could not open Secret Title", IllegalStateException("Secret Title"))
        }

        assertEquals(listOf(mapOf("event.name" to "error", "operation" to "loadSongs")), sent)
    }

    @Test
    fun `logError sends an operation once and at most 20 a session`() = runTest {
        val sent = analyticsRecords { analytics ->
            repeat(100) { analytics.logError("loadImage", "offline", IllegalStateException()) }
            repeat(25) { analytics.logError("operation$it", "offline", IllegalStateException()) }
        }

        assertEquals(1, sent.count { it["operation"] == "loadImage" })
        assertEquals(20, sent.size)
    }

    /** Every attribute of every record that [log] makes a started reporter's analytics send. */
    private fun TestScope.analyticsRecords(log: (Analytics) -> Unit): List<Map<String, String>> {
        val reporter = reporter()
        reporter.start()
        advanceTimeBy(1.seconds)
        bodiesSent()
        log(reporter.analytics)
        advanceTimeBy(5.minutes)
        return bodiesSent().flatMap { body ->
            body.split(""""timeUnixNano"""").drop(1).map { record ->
                ATTRIBUTE.findAll(record).associate { it.groupValues[1] to it.groupValues[2] }
            }
        }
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
        val TIMESTAMP = Regex(""""timeUnixNano":"\d+"""")
        val EVENT_NAME = Regex(""""eventName":"([^"]+)"""")

        // Any value kind, so an attribute that should not be there can't hide.
        val ATTRIBUTE = Regex("""\{"key":"([^"]+)","value":\{"\w+":"?([^"}]*)"?\}\}""")

        const val SECRET_TEXT = "Failed to load Secret Title from /home/alice/01 Secret Title.txt " +
            "(content://com.android.externalstorage.documents/tree/primary%3ASecret) for alice@example.org"

        val BROWSER_CRASH_ATTRIBUTES = """
            "attributes":[{"key":"event.name","value":{"stringValue":"crash"}},
            {"key":"exception_class","value":{"stringValue":"TypeError"}},
            {"key":"thread","value":{"stringValue":"main"}},
            {"key":"stack","value":{"stringValue":
            "TypeError\n    at open (https://…/app.js:12:345)\n    at https://…:1:2"}},
            {"key":"recent_errors","value":{"stringValue":"Importer"}}]
        """.trimIndent().replace("\n", "")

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
