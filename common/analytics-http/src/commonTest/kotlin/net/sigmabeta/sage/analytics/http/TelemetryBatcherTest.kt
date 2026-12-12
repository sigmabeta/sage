// Virtual-time control (StandardTestDispatcher, advanceTimeBy, runCurrent) is experimental API.
@file:OptIn(ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.analytics.http

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.connectivity.NetworkStatus
import net.sigmabeta.sage.connectivity.NetworkStatusProvider
import net.sigmabeta.sage.testing.RecordingHatchet
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class TelemetryBatcherTest {
    private val fileSystem = FakeFileSystem()
    private val path = "/telemetry/queue.jsonl".toPath()
    private val hatchet = RecordingHatchet()
    private var consent = true
    private val transport = ScriptedTransport()

    private val appInfo =
        AppInfo(isDebug = false, versionName = "1", versionCode = 1, buildTimeMs = null, buildBranch = "b")

    private class ScriptedTransport : TelemetryTransport {
        val bodies = mutableListOf<String>()
        val results = ArrayDeque<SendResult>()

        /** When set, the next send waits for it before answering. */
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun send(body: String): SendResult {
            bodies += body
            gate?.let {
                gate = null
                it.await()
            }
            return results.removeFirstOrNull() ?: SendResult.Sent
        }

        /** The event names of each request, in order. */
        fun batches(): List<List<String>> = bodies.map { body ->
            Json.parseToJsonElement(body).jsonObject.getValue("resourceLogs").jsonArray[0].jsonObject
                .getValue("scopeLogs").jsonArray[0].jsonObject.getValue("logRecords").jsonArray
                .map { it.jsonObject.getValue("body").jsonObject.getValue("stringValue").jsonPrimitive.content }
        }
    }

    private class FakeNetwork(initial: NetworkStatus) : NetworkStatusProvider {
        override val status = MutableStateFlow(initial)
        override suspend fun checkApiAvailability() = Unit
    }

    private inner class Harness(scope: TestScope, maxQueued: Int, network: NetworkStatusProvider?) {
        private val clock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(scope.testScheduler.currentTime)
        }
        val config = AnalyticsHttpConfig(
            endpoint = "https://collector.example/v1/logs",
            token = "t",
            installId = "i",
            serviceName = "s",
            appInfo = appInfo,
            consent = { consent },
            maxQueuedEvents = maxQueued,
            maxBatchSize = 2,
            flushInterval = 10.seconds,
            initialBackoff = 30.seconds,
            maxBackoff = 60.seconds,
        )
        val queue = TelemetryQueue(fileSystem, path, maxQueued, hatchet)
        private val encoder = OtlpJsonEncoder("s", "i", appInfo, clock)
        val batcher = TelemetryBatcher(
            queue = queue,
            transport = transport,
            encoder = encoder,
            config = config,
            scope = scope.backgroundScope,
            dispatcher = StandardTestDispatcher(scope.testScheduler),
            clock = clock,
            networkStatusProvider = network,
            hatchet = hatchet,
        )

        fun enqueue(vararg names: String) = names.forEach { batcher.enqueue(encoder.encodeRecord(TelemetryEvent(it))) }
    }

    private fun TestScope.harness(maxQueued: Int = 500, network: NetworkStatusProvider? = null) =
        Harness(this, maxQueued, network)

    private fun TestScope.advance(by: Duration) {
        advanceTimeBy(by)
        runCurrent()
    }

    @Test
    fun `flushes on start in batches until the queue is empty`() = runTest {
        val h = harness()
        h.enqueue("a", "b", "c")

        h.batcher.start()
        runCurrent()

        assertEquals(listOf(listOf("a", "b"), listOf("c")), transport.batches())
        assertEquals(0, h.queue.size)
    }

    @Test
    fun `an empty queue sends nothing`() = runTest {
        harness().batcher.start()
        advance(30.seconds)

        assertEquals(emptyList(), transport.bodies)
    }

    @Test
    fun `flushes every interval`() = runTest {
        val h = harness()
        h.batcher.start()
        runCurrent()
        h.enqueue("a")
        advance(9.seconds)
        assertEquals(emptyList(), transport.batches())

        advance(1.seconds)

        assertEquals(listOf(listOf("a")), transport.batches())
    }

    @Test
    fun `holds events while offline and flushes when the network comes online`() = runTest {
        val network = FakeNetwork(NetworkStatus.OFFLINE)
        val h = harness(network = network)
        h.enqueue("a")
        h.batcher.start()
        advance(10.seconds)
        network.status.value = NetworkStatus.ONLINE_API_UNREACHABLE
        runCurrent()
        assertEquals(emptyList(), transport.bodies)

        network.status.value = NetworkStatus.ONLINE
        runCurrent()

        assertEquals(listOf(listOf("a")), transport.batches())
    }

    @Test
    fun `backs off after a failure, and success resets the backoff`() = runTest {
        val h = harness()
        transport.results += SendResult.Retry(null)
        h.enqueue("a")
        h.batcher.start()
        runCurrent()
        assertEquals(1, transport.bodies.size)

        // The interval fires at 10 s and 20 s, both inside the 30 s backoff.
        advance(20.seconds)
        assertEquals(1, transport.bodies.size)

        advance(10.seconds)
        assertEquals(listOf(listOf("a"), listOf("a")), transport.batches())
        assertEquals(0, h.queue.size)

        // After the success a new failure waits the initial 30 s again, not a doubled 60 s.
        transport.results += SendResult.Retry(null)
        h.enqueue("b")
        advance(10.seconds) // t = 40 s: sends and fails
        assertEquals(3, transport.bodies.size)
        advance(20.seconds) // t = 60 s: still waiting
        assertEquals(3, transport.bodies.size)
        advance(10.seconds) // t = 70 s: the wait is over
        assertEquals(4, transport.bodies.size)
    }

    @Test
    fun `doubles the backoff up to the cap`() = runTest {
        val h = harness()
        repeat(3) { transport.results += SendResult.Retry(null) }
        h.enqueue("a")
        h.batcher.start()
        runCurrent() // t = 0: fails, waits 30 s

        advance(30.seconds) // t = 30: fails, waits 60 s
        assertEquals(2, transport.bodies.size)
        advance(50.seconds)
        assertEquals(2, transport.bodies.size)
        advance(10.seconds) // t = 90: fails, waits 60 s (capped)
        assertEquals(3, transport.bodies.size)
        advance(50.seconds)
        assertEquals(3, transport.bodies.size)
        advance(10.seconds) // t = 150: succeeds
        assertEquals(4, transport.bodies.size)
        assertEquals(0, h.queue.size)
    }

    @Test
    fun `a longer Retry-After wins over the backoff`() = runTest {
        val h = harness()
        transport.results += SendResult.Retry(afterMs = 100_000)
        h.enqueue("a")
        h.batcher.start()
        runCurrent()

        advance(90.seconds)
        assertEquals(1, transport.bodies.size)
        advance(10.seconds)
        assertEquals(2, transport.bodies.size)
    }

    @Test
    fun `a rejected batch is dropped and the next one is sent`() = runTest {
        val h = harness()
        transport.results += SendResult.Rejected(400)
        h.enqueue("a", "b", "c")

        h.batcher.start()
        runCurrent()

        assertEquals(listOf(listOf("a", "b"), listOf("c")), transport.batches())
        assertEquals(0, h.queue.size)
    }

    @Test
    fun `with consent off a flush clears the queue and sends nothing`() = runTest {
        val h = harness()
        h.enqueue("a", "b")
        runCurrent()
        consent = false

        h.batcher.start()
        runCurrent()

        assertEquals(emptyList(), transport.bodies)
        assertEquals(0, h.queue.size)
        assertFalse(fileSystem.exists(path))
    }

    @Test
    fun `flushes never overlap`() = runTest {
        val h = harness()
        h.enqueue("a", "b", "c")
        transport.gate = CompletableDeferred()
        val gate = transport.gate!!

        h.batcher.start()
        runCurrent()
        advance(20.seconds) // two interval triggers while the first send hangs
        assertEquals(1, transport.bodies.size)

        gate.complete(Unit)
        runCurrent()

        assertEquals(listOf(listOf("a", "b"), listOf("c")), transport.batches())
    }

    @Test
    fun `records pushed out of the queue during a send are not removed twice`() = runTest {
        val h = harness(maxQueued = 3)
        h.enqueue("a", "b", "c")
        transport.gate = CompletableDeferred()
        val gate = transport.gate!!
        h.batcher.start()
        runCurrent() // sending [a, b]

        h.enqueue("d", "e") // the bound drops a and b
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertEquals(listOf(listOf("a", "b"), listOf("c", "d"), listOf("e")), transport.batches())
    }
}
