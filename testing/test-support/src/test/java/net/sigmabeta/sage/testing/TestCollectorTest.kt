package net.sigmabeta.sage.testing

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.logging.BluntHatchet
import net.sigmabeta.sage.telemetry.InstallIdStore
import net.sigmabeta.sage.telemetry.Telemetry
import net.sigmabeta.sage.telemetry.TelemetryDevice
import net.sigmabeta.sage.telemetry.TelemetryPlatform
import net.sigmabeta.sage.telemetry.TelemetryReporter
import net.sigmabeta.sage.telemetry.TelemetrySession
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** The collector against a real reporter, on the HTTP engine apps use. */
class TestCollectorTest {
    private val directory = Files.createTempDirectory("test-collector").toFile()
    private val queue = File(directory, "queue.jsonl")
    private val collector = TestCollector()

    @AfterTest
    fun tearDown() {
        collector.close()
        directory.deleteRecursively()
    }

    @Test
    fun `an Event left in the queue by one launch arrives with the next`() {
        launch {
            collector.await("app_open")
            collector.awaitQueueEmpty(queue)
            recordError("Importer")
            collector.await("Importer", queue = queue)
        }
        assertFalse("Importer" in collector.bodies.joinToString())

        val sent = launch { collector.await("Importer") }

        assertTrue("app_open" in sent, sent)
        assertEquals(sent, collector.bodies.joinToString("\n"))
    }

    @Test
    fun `the sent event is in bodies once awaitQueueEmpty returns`() {
        launch {
            collector.await("app_open")
            collector.awaitQueueEmpty(queue)
            val sent = collector.bodies.joinToString("\n")
            assertTrue("app_open" in sent, sent)
        }
    }

    @Test
    fun `awaitQueueEmpty fails and names what is still queued`() {
        queue.writeText("""{"eventName":"still_queued"}""" + "\n")

        val failure = assertFailsWith<AssertionError> { collector.awaitQueueEmpty(queue, timeout = 50.milliseconds) }

        assertTrue("not empty after 50ms" in failure.message.orEmpty(), failure.message)
        assertTrue("still_queued" in failure.message.orEmpty(), failure.message)
    }

    @Test
    fun `awaitQueueEmpty returns when the queue file is missing`() {
        assertFalse(queue.exists())

        collector.awaitQueueEmpty(queue, timeout = 50.milliseconds)
    }

    @Test
    fun `text that never arrives fails and is named`() {
        val failure = assertFailsWith<AssertionError> { collector.await("Importer", timeout = 50.milliseconds) }

        assertTrue("No [Importer] after 50ms" in failure.message.orEmpty(), failure.message)
    }

    @Test
    fun `a request to another path is refused and not kept`() {
        val connection = URI(collector.endpoint.url + "/other").toURL().openConnection() as HttpURLConnection

        assertEquals(404, connection.responseCode)
        assertEquals(emptyList(), collector.bodies)
    }

    /** Runs [use] in one launch of an app over [directory], then ends that launch. */
    private fun <R> launch(use: Telemetry.() -> R): R {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val client = HttpClient(OkHttp)
        val reporter = TelemetryReporter(
            serviceName = "sage-sample",
            endpoint = collector.endpoint,
            device = TelemetryDevice(TelemetryPlatform.DESKTOP, osVersion = "", modelIdentifier = "", abi = ""),
            session = TelemetrySession(),
            installIdStore = InstallIdStore(FakeStorage()),
            consent = FakeTelemetryConsent(),
            appInfo = AppInfo(
                isDebug = false,
                versionName = "1",
                versionCode = 1,
                buildTimeMs = null,
                buildBranch = "main",
            ),
            httpClient = { client },
            fileSystem = FileSystem.SYSTEM,
            queuePath = queue.toOkioPath(),
            scope = scope,
            dispatchers = SageDispatchers.single(Dispatchers.Default),
            hatchet = BluntHatchet(),
        )
        reporter.start()
        try {
            return reporter.telemetry.use()
        } finally {
            scope.cancel()
            client.close()
        }
    }
}
