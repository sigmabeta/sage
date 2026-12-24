package net.sigmabeta.sage.testing

import net.sigmabeta.sage.telemetry.TelemetryEndpoint
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * A Telemetry collector on this machine's loopback address that accepts every request and keeps its body, so that a
 * test can start an app's real graph and see what it sends. It runs on real threads and real time, so use it without
 * `runTest`. [close] it after each test.
 *
 * It answers one request per connection, and only one whose length is stated, which is how Telemetry sends. A plain
 * socket and not the JDK's own HTTP server, which Android's API doesn't have: Android host tests use this too.
 */
class TestCollector : AutoCloseable {
    private val received = CopyOnWriteArrayList<String>()
    private val server = ServerSocket(0, BACKLOG, InetAddress.getByName(HOST))

    init {
        thread(name = "TestCollector", isDaemon = true) { acceptUntilClosed() }
    }

    /** Give this to the graph under test. */
    val endpoint: TelemetryEndpoint =
        TelemetryEndpoint(url = "http://$HOST:${server.localPort}$PATH", token = "test-token")

    /** The body of every request so far, in order. */
    val bodies: List<String> get() = received.toList()

    /**
     * Blocks until each of [texts] is in some body, and returns all bodies, one per line. With [queue], the app's
     * queue file, a text found there counts too. A launch's first flush keeps sending until the queue is empty, so
     * an Event recorded after `app_open` can still go out in that flush; wait with [awaitQueueEmpty] before
     * recording one that must wait for the next launch. Fails after [timeout], naming what is missing.
     */
    fun await(vararg texts: String, queue: File? = null, timeout: Duration = 30.seconds): String {
        val started = TimeSource.Monotonic.markNow()
        while (true) {
            // The queue first: an Event sent in between is then in the bodies.
            val queued = queue?.readTextOrEmpty().orEmpty()
            val sent = bodies.joinToString("\n")
            val missing = texts.filter { it !in sent && it !in queued }
            if (missing.isEmpty()) return sent
            if (started.elapsedNow() >= timeout) {
                val lines = listOf("No $missing after $timeout. Sent:", sent, "Queued:", queued)
                throw AssertionError(lines.joinToString("\n"))
            }
            Thread.sleep(POLL_MS)
        }
    }

    /**
     * Blocks until [queue] holds no records, for example once a launch's first flush has removed `app_open`. A
     * missing file counts as empty. Fails after [timeout], naming what is still queued.
     */
    fun awaitQueueEmpty(queue: File, timeout: Duration = 30.seconds) {
        val started = TimeSource.Monotonic.markNow()
        while (true) {
            val queued = queue.readTextOrEmpty()
            if (queued.isBlank()) return
            if (started.elapsedNow() >= timeout) {
                val lines = listOf("Queue $queue is not empty after $timeout:", queued)
                throw AssertionError(lines.joinToString("\n"))
            }
            Thread.sleep(POLL_MS)
        }
    }

    override fun close() = server.close()

    private fun acceptUntilClosed() {
        while (!server.isClosed) {
            try {
                server.accept().use(::answer)
            } catch (_: IOException) {
                // Closed, or a client that went away, as a launch the test ends does. Take the next.
            }
        }
    }

    private fun answer(client: Socket) {
        client.soTimeout = READ_TIMEOUT_MS
        val input = client.getInputStream().buffered()
        val headers = generateSequence { input.readHeaderLine().ifEmpty { null } }.toList()
        val length = headers.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()?.toIntOrNull()
        var body: String? = null
        val status = when {
            !headers.firstOrNull().orEmpty().startsWith("POST $PATH ") -> "404 Not Found"

            length == null -> "411 Length Required"

            else -> {
                val bytes = ByteArray(length)
                DataInputStream(input).readFully(bytes)
                body = bytes.decodeToString()
                "200 OK"
            }
        }
        val response = listOf("HTTP/1.1 $status", "Content-Length: 0", "Connection: close")
        client.getOutputStream().write(response.joinToString("\r\n", postfix = "\r\n\r\n").encodeToByteArray())
        body?.let { received += it }
    }

    /** One line without its CRLF. */
    private fun InputStream.readHeaderLine(): String = buildString {
        while (true) {
            when (val byte = read()) {
                -1 -> throw IOException("The client closed the connection inside the headers.")
                '\n'.code -> break
                '\r'.code -> Unit
                else -> append(byte.toChar())
            }
        }
    }

    /** Empty when there is no file, or when it is replaced while being read. */
    private fun File.readTextOrEmpty(): String = try {
        readText()
    } catch (_: IOException) {
        ""
    }

    private companion object {
        const val HOST = "127.0.0.1"
        const val PATH = "/v1/logs"
        const val BACKLOG = 50
        const val READ_TIMEOUT_MS = 5_000
        const val POLL_MS = 20L
    }
}
