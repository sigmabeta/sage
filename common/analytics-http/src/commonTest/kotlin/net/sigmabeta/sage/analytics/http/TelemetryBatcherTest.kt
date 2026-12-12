// Virtual-time control (StandardTestDispatcher, advanceTimeBy, runCurrent) is experimental API.
@file:OptIn(ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.analytics.http

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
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
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class TelemetryBatcherTest {
    private val fileSystem = FakeFileSystem()
    private val flaky = FlakyFileSystem(fileSystem)
    private val path = "/telemetry/queue.jsonl".toPath()
    private val hatchet = RecordingHatchet()
    private var consent = true
    private var consentThrows = false
    private val transport = ScriptedTransport()

    private val appInfo =
        AppInfo(isDebug = false, versionName = "1", versionCode = 1, buildTimeMs = null, buildBranch = "b")

    private class ScriptedTransport : TelemetryTransport {
        val bodies = mutableListOf<String>()
        val results = ArrayDeque<SendResult>()

        /** When set, the next send runs it instead of answering, as an engine call would. */
        var engineCall: (suspend () -> SendResult)? = null

        /** When set, the next send waits for it before answering. */
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun send(body: String): SendResult {
            bodies += body
            gate?.let {
                gate = null
                it.await()
            }
            engineCall?.let {
                engineCall = null
                return it()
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

    /** Fails the okio operations named in [failing] with an I/O error, as a full or read-only disk does. */
    private class FlakyFileSystem(delegate: FileSystem) : ForwardingFileSystem(delegate) {
        val failing = mutableSetOf<String>()

        /** Operations that fail with something other than an I/O error. */
        val crashing = mutableSetOf<String>()

        override fun onPathParameter(path: Path, functionName: String, parameterName: String): Path {
            if (functionName in failing) throw IOException("injected $functionName failure")
            check(functionName !in crashing) { "injected $functionName crash" }
            return path
        }
    }

    /** A scope standing in for the app's: a plain child Job, so an escaped exception cancels it. */
    private fun TestScope.appScope(): Pair<Job, CoroutineScope> {
        val job = Job(backgroundScope.coroutineContext[Job])
        return job to CoroutineScope(backgroundScope.coroutineContext + job)
    }

    /** The event names in the queue file, as a restart would load them. */
    private fun namesOnDisk(): List<String> = TelemetryQueue(fileSystem, path, 500, hatchet).peek(500).map {
        it.getValue("logRecord").jsonObject.getValue("body").jsonObject.getValue("stringValue").jsonPrimitive.content
    }

    private class FakeNetwork(initial: NetworkStatus) : NetworkStatusProvider {
        override val status = MutableStateFlow(initial)
        override suspend fun checkApiAvailability() = Unit
    }

    private inner class Harness(
        scope: TestScope,
        maxQueued: Int,
        maxBatchSize: Int,
        network: NetworkStatusProvider?,
        workScope: CoroutineScope,
        wallClock: Clock?,
    ) {
        private val clock = wallClock ?: object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(scope.testScheduler.currentTime)
        }
        val config = AnalyticsHttpConfig(
            endpoint = "https://collector.example/v1/logs",
            token = "t",
            installId = "i",
            serviceName = "s",
            appInfo = appInfo,
            consent = { if (consentThrows) error("settings unavailable") else consent },
            maxQueuedEvents = maxQueued,
            maxBatchSize = maxBatchSize,
            flushInterval = 10.seconds,
            initialBackoff = 30.seconds,
            maxBackoff = 60.seconds,
        )
        val queue = TelemetryQueue(flaky, path, maxQueued, hatchet)
        private val encoder = OtlpJsonEncoder("s", "i", appInfo, clock)
        val batcher = TelemetryBatcher(
            queue = queue,
            transport = transport,
            encoder = encoder,
            config = config,
            consent = ConsentCheck(config.consent, hatchet),
            scope = workScope,
            dispatcher = StandardTestDispatcher(scope.testScheduler),
            timeSource = scope.testScheduler.timeSource,
            networkStatusProvider = network,
            hatchet = hatchet,
        )

        fun enqueue(vararg names: String) = names.forEach { batcher.enqueue(encoder.encodeRecord(TelemetryEvent(it))) }
    }

    private fun TestScope.harness(
        maxQueued: Int = 500,
        maxBatchSize: Int = 2,
        network: NetworkStatusProvider? = null,
        workScope: CoroutineScope = backgroundScope,
        wallClock: Clock? = null,
    ) = Harness(this, maxQueued, maxBatchSize, network, workScope, wallClock)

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

    @Test
    fun `stops sending and clears the queue when consent is revoked during a flush`() = runTest {
        val h = harness()
        h.enqueue("a", "b", "c", "d", "e", "f")
        transport.gate = CompletableDeferred()
        val gate = transport.gate!!
        h.batcher.start()
        runCurrent() // sending [a, b]

        consent = false
        gate.complete(Unit)
        runCurrent()

        assertEquals(listOf(listOf("a", "b")), transport.batches())
        assertEquals(0, h.queue.size)
    }

    @Test
    fun `a batch partly pushed out during its send removes only the survivor`() = runTest {
        val h = harness(maxQueued = 10, maxBatchSize = 3)
        h.enqueue("a", "b", "c", "d", "e", "f", "g", "h", "i", "j")
        transport.gate = CompletableDeferred()
        val gate = transport.gate!!
        h.batcher.start()
        runCurrent() // sending [a, b, c]

        h.enqueue("k") // past the bound: evicts down to 9, which drops a and b but not c
        runCurrent()
        assertEquals(9, h.queue.size)
        gate.complete(Unit)
        runCurrent()

        // c was delivered and removed once; d onwards and the newcomer k are all still sent.
        assertEquals(
            listOf(listOf("a", "b", "c"), listOf("d", "e", "f"), listOf("g", "h", "i"), listOf("j", "k")),
            transport.batches(),
        )
    }

    @Test
    fun `cancelling the scope during a send leaves the batch queued`() = runTest {
        val work = Job(backgroundScope.coroutineContext[Job])
        val h = harness(workScope = CoroutineScope(backgroundScope.coroutineContext + work))
        h.enqueue("a", "b", "c")
        transport.gate = CompletableDeferred()
        h.batcher.start()
        runCurrent() // sending [a, b]

        work.cancel()
        runCurrent()

        assertEquals(1, transport.bodies.size)
        assertEquals(3, h.queue.size)
        assertEquals(3, TelemetryQueue(fileSystem, path, 500, hatchet).size)
    }

    @Test
    fun `a second start adds no second set of triggers`() = runTest {
        val network = FakeNetwork(NetworkStatus.ONLINE)
        val h = harness(network = network)

        h.batcher.start()
        h.batcher.start()
        runCurrent()

        assertEquals(1, network.status.subscriptionCount.value)
    }

    @Test
    fun `an online edge during the backoff sends nothing`() = runTest {
        val network = FakeNetwork(NetworkStatus.ONLINE)
        val h = harness(network = network)
        transport.results += SendResult.Retry(null)
        h.enqueue("a")
        h.batcher.start()
        runCurrent() // t = 0: fails, waits 30 s

        advance(5.seconds)
        network.status.value = NetworkStatus.OFFLINE
        runCurrent()
        network.status.value = NetworkStatus.ONLINE
        runCurrent()

        assertEquals(1, transport.bodies.size)
    }

    @Test
    fun `caps a server Retry-After at four times the maximum backoff`() = runTest {
        val h = harness()
        transport.results += SendResult.Retry(afterMs = 86_400_000)
        h.enqueue("a")
        h.batcher.start()
        runCurrent() // maxBackoff is 60 s, so the wait is capped at 240 s

        advance(239.seconds)
        assertEquals(1, transport.bodies.size)
        advance(1.seconds)
        assertEquals(2, transport.bodies.size)
    }

    @Test
    fun `times the backoff on the monotonic source, not the wall clock`() = runTest {
        val frozen = object : Clock {
            override fun now(): Instant = Instant.fromEpochSeconds(0)
        }
        val h = harness(wallClock = frozen)
        transport.results += SendResult.Retry(null)
        h.enqueue("a")
        h.batcher.start()
        runCurrent()

        advance(30.seconds)

        assertEquals(2, transport.bodies.size)
    }

    @Test
    fun `a failed append keeps the reporter running and the record in memory`() = runTest {
        val (app, scope) = appScope()
        val h = harness(workScope = scope)
        flaky.failing += setOf("appendingSink", "sink")
        h.enqueue("a")
        runCurrent()

        flaky.failing.clear()
        h.enqueue("b")
        h.batcher.start()
        runCurrent()

        assertTrue(app.isActive)
        assertEquals(listOf(listOf("a", "b")), transport.batches())
    }

    @Test
    fun `a failed rewrite keeps the reporter running and the next write repairs the file`() = runTest {
        val (app, scope) = appScope()
        val h = harness(workScope = scope)
        h.enqueue("a", "b")
        runCurrent()
        flaky.failing += "atomicMove"
        h.batcher.start()
        runCurrent() // sends [a, b]; rewriting the file without them fails

        assertTrue(app.isActive)
        assertEquals(0, h.queue.size)
        flaky.failing.clear()
        h.enqueue("c")
        runCurrent()

        // The file is rewritten from memory, so a restart wouldn't send a and b again.
        assertEquals(listOf("c"), namesOnDisk())
        advance(10.seconds)
        assertEquals(listOf(listOf("a", "b"), listOf("c")), transport.batches())
    }

    @Test
    fun `a failed read on load keeps the reporter running and sends later records`() = runTest {
        val (app, scope) = appScope()
        val h = harness(workScope = scope)
        h.enqueue("old")
        runCurrent()
        val restarted = harness(workScope = scope)
        flaky.failing += "source"

        restarted.enqueue("new")
        restarted.batcher.start()
        runCurrent()

        assertTrue(app.isActive)
        assertEquals(listOf(listOf("new")), transport.batches())
    }

    @Test
    fun `a failed clear keeps the reporter running and cleared records never come back`() = runTest {
        val (app, scope) = appScope()
        val h = harness(workScope = scope)
        h.enqueue("a")
        runCurrent()
        consent = false
        flaky.failing += "delete"
        h.batcher.start()
        runCurrent()

        assertTrue(app.isActive)
        assertEquals(0, h.queue.size)
        consent = true
        flaky.failing.clear()
        h.enqueue("b")
        runCurrent()

        assertEquals(listOf("b"), namesOnDisk())
        advance(10.seconds)
        assertEquals(listOf(listOf("b")), transport.batches())
    }

    @Test
    fun `a throwing consent check skips the flush and keeps the queue`() = runTest {
        val (app, scope) = appScope()
        val h = harness(workScope = scope)
        h.enqueue("a")
        runCurrent()
        consentThrows = true

        h.batcher.start()
        runCurrent()

        assertTrue(app.isActive)
        assertEquals(emptyList(), transport.bodies)
        assertEquals(1, h.queue.size)
        consentThrows = false
        advance(10.seconds)
        assertEquals(listOf(listOf("a")), transport.batches())
    }

    @Test
    fun `a consent check that throws between batches stops the flush and keeps the rest`() = runTest {
        val (app, scope) = appScope()
        val h = harness(workScope = scope)
        h.enqueue("a", "b", "c")
        transport.gate = CompletableDeferred()
        val gate = transport.gate!!
        h.batcher.start()
        runCurrent() // sending [a, b]

        consentThrows = true
        gate.complete(Unit)
        runCurrent()

        assertTrue(app.isActive)
        assertEquals(1, h.queue.size)
        consentThrows = false
        advance(10.seconds)
        assertEquals(listOf(listOf("a", "b"), listOf("c")), transport.batches())
    }

    @Test
    fun `a file system failure that is not I-O keeps the reporter running`() = runTest {
        val (app, scope) = appScope()
        val h = harness(workScope = scope)
        h.enqueue("a", "b")
        runCurrent()
        flaky.crashing += "atomicMove"
        h.batcher.start()
        runCurrent() // sends [a, b]; rewriting the file crashes

        assertTrue(app.isActive)
        flaky.crashing.clear()
        h.enqueue("c")
        advance(10.seconds)

        assertEquals(listOf(listOf("a", "b"), listOf("c")), transport.batches())
        assertEquals(emptyList(), namesOnDisk())
    }

    @Test
    fun `an engine-thrown cancellation backs off and the interval still sends afterwards`() = runTest {
        val (app, scope) = appScope()
        val h = harness(workScope = scope)
        h.enqueue("a")
        runCurrent()
        // The real transport's containment, around an engine that throws a cancellation of its own.
        transport.engineCall = {
            containedSuspending(hatchet, "send", SendResult.Retry(afterMs = null)) {
                throw CancellationException("engine")
            }
        }

        h.batcher.start()
        runCurrent()
        advance(40.seconds) // the 30 s backoff passes; the next interval tick sends

        assertTrue(app.isActive)
        assertEquals(listOf(listOf("a"), listOf("a")), transport.batches())
        assertEquals(0, h.queue.size)
    }

    @Test
    fun `a failed clear is retried by the next flush while consent stays off, so a restart sends nothing old`() =
        runTest {
            val (app, scope) = appScope()
            val h = harness(workScope = scope)
            h.enqueue("a")
            runCurrent()
            consent = false
            flaky.failing += "delete"
            h.batcher.start()
            runCurrent()
            assertEquals(listOf("a"), namesOnDisk())

            flaky.failing.clear()
            advance(10.seconds) // nothing enqueued; the interval flush retries the delete

            assertTrue(app.isActive)
            assertEquals(emptyList(), namesOnDisk())
            scope.coroutineContext[Job]!!.cancel()
            consent = true
            val restarted = harness()
            restarted.batcher.start()
            advance(10.seconds)
            assertEquals(emptyList(), transport.bodies)
        }

    @Test
    fun `an auth failure keeps the batch and backs off instead of dropping it`() = runTest {
        val h = harness()
        transport.results += SendResult.Unauthorized(401)
        h.enqueue("a", "b", "c")

        h.batcher.start()
        runCurrent()
        assertEquals(listOf(listOf("a", "b")), transport.batches()) // the flush stops at the failure
        assertEquals(3, h.queue.size)
        advance(20.seconds) // inside the 30 s backoff: the interval doesn't send
        assertEquals(1, transport.bodies.size)

        advance(10.seconds)
        assertEquals(listOf(listOf("a", "b"), listOf("a", "b"), listOf("c")), transport.batches())
        assertEquals(0, h.queue.size)
        assertEquals(1, hatchet.formatted.count { "refused the token (401)" in it })
    }
}
