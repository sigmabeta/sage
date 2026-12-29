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
import okhttp3.Interceptor
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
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
        val releaseResponse = CountDownLatch(1)
        launch(releaseResponse) {
            try {
                awaitQueued("app_open")
                releaseResponse.countDown()
                collector.awaitQueueEmpty(queue)
                val queued = queue.readText()
                assertTrue(queued.isBlank(), queued)
                val sent = collector.bodies.joinToString("\n")
                assertTrue("app_open" in sent, sent)
            } finally {
                releaseResponse.countDown()
            }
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

    /** Polls [queue] until it holds [text], without going through the collector. */
    private fun awaitQueued(text: String) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (true) {
            val queued = try {
                queue.readText()
            } catch (_: IOException) {
                ""
            }
            if (text in queued) return
            check(System.nanoTime() < deadline) { "No [$text] in $queue" }
            Thread.sleep(10)
        }
    }

    /** Runs [use] in one launch of an app over [directory], then ends that launch. */
    private fun <R> launch(releaseResponse: CountDownLatch? = null, use: Telemetry.() -> R): R {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val client = HttpClient(OkHttp) {
            if (releaseResponse != null) {
                engine {
                    addInterceptor(
                        Interceptor { chain ->
                            val response = chain.proceed(chain.request())
                            releaseResponse.await()
                            response
                        },
                    )
                }
            }
        }
        val reporter = TelemetryReporter(
            serviceName = "sage-sample",
            endpoint = collector.endpoint,
            device = TelemetryDevice(TelemetryPlatform.DESKTOP, osVersion = "", modelIdentifier = "", abi = ""),
            session = TelemetrySession(),
            installIdStore = InstallIdStore(FakeStorage()),
            consent = FakeTelemetryConsent(),
            appInfo = AppInfo(
                isDebug = false,
                versionName = "1.0.0",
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
