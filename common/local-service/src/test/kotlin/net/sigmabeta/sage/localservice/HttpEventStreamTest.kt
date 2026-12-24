// Wire and file text reads closer to the real bytes with its escapes visible.
@file:Suppress("StringShouldBeRawString")

package net.sigmabeta.sage.localservice

import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HttpEventStreamTest {
    private val contract = ApiContract(versionHeader = "My-App-Api-Version")
    private val dir = Files.createTempDirectory("ls")
    private val socket = dir.resolve("s.sock")
    private val release = CountDownLatch(1)
    private val request = CompletableFuture<List<String>>()

    @AfterTest
    fun cleanUp() {
        release.countDown()
    }

    /** Serves one connection: records the request head, writes [response], then holds the connection open. */
    private fun serve(input: InputStream, output: OutputStream, response: String, hold: Boolean) {
        request.complete(generateSequence { readLine(input) }.takeWhile { it.isNotEmpty() }.toList())
        output.write(response.toByteArray())
        output.flush()
        if (hold) release.await(10, TimeUnit.SECONDS)
    }

    private fun unixServer(response: String, hold: Boolean = false) {
        val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
        server.bind(UnixDomainSocketAddress.of(socket))
        thread(isDaemon = true) {
            server.use {
                server.accept().use { channel ->
                    serve(Channels.newInputStream(channel), Channels.newOutputStream(channel), response, hold)
                }
            }
        }
    }

    private fun tcpServer(response: String, hold: Boolean = false): Int {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            server.use {
                server.accept().use { s -> serve(s.getInputStream(), s.getOutputStream(), response, hold) }
            }
        }
        return server.localPort
    }

    private fun ok(body: String, chunked: Boolean = false): String = if (chunked) {
        val chunks = body.chunked(7).joinToString("") { "${it.length.toString(16)}\r\n$it\r\n" }
        "HTTP/1.1 200 OK\r\nMy-App-Api-Version: 1\r\nTransfer-Encoding: chunked\r\n\r\n${chunks}0\r\n\r\n"
    } else {
        "HTTP/1.1 200 OK\r\nmy-app-api-version: 1\r\nContent-Type: text/event-stream\r\n\r\n$body"
    }

    private val frames = SseFrames.frame("hello", "{\"v\":1}") + SseFrames.KEEPALIVE + SseFrames.frame("", "two\nlines")

    @Test
    fun `a local stream reads frames until the service ends it`() {
        unixServer(ok(frames))

        HttpEventStream.open(
            ServiceEndpoint.Local(socket.toString()),
            EventStreamRequest("/v1/events?since=3", contract, headers = mapOf("User-Agent" to "my-app/dev")),
        ).use { stream ->
            assertEquals(SseEvent("hello", "{\"v\":1}"), stream.next())
            assertEquals(SseEvent("message", "two\nlines"), stream.next())
            assertNull(stream.next())
        }
        val head = request.get(5, TimeUnit.SECONDS)
        assertEquals("GET /v1/events?since=3 HTTP/1.1", head.first())
        assertTrue("Host: localhost" in head)
        assertTrue("Accept: text/event-stream" in head)
        assertTrue("Connection: close" in head)
        assertTrue("User-Agent: my-app/dev" in head)
        assertTrue(head.none { it.startsWith("Authorization") })
    }

    @Test
    fun `a chunked stream decodes across chunk boundaries`() {
        unixServer(ok(frames, chunked = true))

        val stream = HttpEventStream.open(ServiceEndpoint.Local(socket.toString()), EventStreamRequest("/e", contract))
        stream.use {
            assertEquals(SseEvent("hello", "{\"v\":1}"), it.next())
            assertEquals(SseEvent("message", "two\nlines"), it.next())
            assertNull(it.next())
        }
    }

    @Test
    fun `a remote stream sends the bearer token and its authority`() {
        val port = tcpServer(ok(frames))

        val endpoint = ServiceEndpoint.Remote("http://127.0.0.1:$port", "tok")
        HttpEventStream.open(endpoint, EventStreamRequest("/e", contract, defaultEventName = "")).use { stream ->
            assertEquals(SseEvent("hello", "{\"v\":1}"), stream.next())
            assertEquals(SseEvent("", "two\nlines"), stream.next())
        }
        val head = request.get(5, TimeUnit.SECONDS)
        assertTrue("Authorization: Bearer tok" in head)
        assertTrue("Host: 127.0.0.1:$port" in head)
    }

    @Test
    fun `a silent remote stream times out`() {
        val port = tcpServer(ok(""), hold = true)

        val endpoint = ServiceEndpoint.Remote("http://127.0.0.1:$port", "t")
        val request = EventStreamRequest("/e", contract, readTimeout = Duration.ofMillis(200))
        val stream = HttpEventStream.open(endpoint, request)
        stream.use { assertFailsWith<SocketTimeoutException> { it.next() } }
    }

    @Test
    fun `close unblocks a waiting reader`() {
        unixServer(ok(""), hold = true)
        val stream = HttpEventStream.open(ServiceEndpoint.Local(socket.toString()), EventStreamRequest("/e", contract))
        val result = CompletableFuture<Result<SseEvent?>>()
        thread(isDaemon = true) { result.complete(runCatching { stream.next() }) }

        Thread.sleep(100)
        stream.close()
        result.get(5, TimeUnit.SECONDS)
    }

    @Test
    fun `a non-200 answer becomes the request's error`() {
        val body = "{\"code\":3,\"message\":\"not allowed\"}"
        unixServer("HTTP/1.1 403 Forbidden\r\nContent-Length: ${body.length}\r\n\r\n$body")

        val error = assertFailsWith<ServiceResponseError> {
            HttpEventStream.open(ServiceEndpoint.Local(socket.toString()), EventStreamRequest("/e", contract))
        }
        assertEquals(403, error.status)
        assertEquals(3, error.code)
        assertEquals("not allowed", error.message)
    }

    @Test
    fun `a custom error mapping receives the status and body`() {
        unixServer("HTTP/1.1 500 Oops\r\nContent-Length: 4\r\n\r\nbad!")

        val request = EventStreamRequest("/e", contract) { status, body -> IllegalStateException("$status $body") }
        val error = assertFailsWith<IllegalStateException> {
            HttpEventStream.open(ServiceEndpoint.Local(socket.toString()), request)
        }
        assertEquals("500 bad!", error.message)
    }

    @Test
    fun `a wrong API version is refused`() {
        unixServer("HTTP/1.1 200 OK\r\nMy-App-Api-Version: 2\r\n\r\n")

        assertFailsWith<ApiVersionError> {
            HttpEventStream.open(ServiceEndpoint.Local(socket.toString()), EventStreamRequest("/e", contract))
        }
    }

    @Test
    fun `a missing socket means nothing is listening`() {
        val error = assertFailsWith<NothingListeningError> {
            HttpEventStream.open(ServiceEndpoint.Local(socket.toString()), EventStreamRequest("/e", contract))
        }
        assertEquals(socket.toString(), error.where)
    }

    @Test
    fun `a remote dial applies the connect timeout and a timeout is a dial failure`() {
        val socket = object : Socket() {
            var timeout: Int? = null
            override fun connect(endpoint: SocketAddress?, timeout: Int) {
                this.timeout = timeout
                throw SocketTimeoutException("connect timed out")
            }
        }
        val endpoint = ServiceEndpoint.Remote("http://127.0.0.1:9", "t")

        val defaultError = assertFailsWith<SocketTimeoutException> {
            HttpEventStream.open(endpoint, EventStreamRequest("/e", contract)) { socket }
        }
        assertEquals(EventStreamRequest.DEFAULT_CONNECT_TIMEOUT.toMillis().toInt(), socket.timeout)
        assertEquals("connect timed out", defaultError.message)

        socket.timeout = null
        val timed = assertFailsWith<SocketTimeoutException> {
            HttpEventStream.open(
                endpoint,
                EventStreamRequest("/e", contract, connectTimeout = Duration.ofMillis(250)),
            ) { socket }
        }
        assertEquals(250, socket.timeout)
        assertEquals("connect timed out", timed.message)
    }

    @Test
    fun `a connect timeout is refused below 1 ms and above Int MAX_VALUE ms`() {
        val expected = "connectTimeout must be from 1 to 2147483647 ms, but was "
        val zero = assertFailsWith<IllegalArgumentException> {
            EventStreamRequest("/e", contract, connectTimeout = Duration.ZERO)
        }
        assertEquals("${expected}PT0S", zero.message)

        val subMillis = assertFailsWith<IllegalArgumentException> {
            EventStreamRequest("/e", contract, connectTimeout = Duration.ofNanos(999_999))
        }
        assertEquals("${expected}PT0.000999999S", subMillis.message)

        val huge = assertFailsWith<IllegalArgumentException> {
            EventStreamRequest("/e", contract, connectTimeout = Duration.ofMillis(Int.MAX_VALUE.toLong() + 1))
        }
        assertTrue(huge.message!!.startsWith(expected), huge.message)

        EventStreamRequest("/e", contract, connectTimeout = Duration.ofMillis(1))
        EventStreamRequest("/e", contract, connectTimeout = Duration.ofMillis(Int.MAX_VALUE.toLong()))
    }

    @Test
    fun `a closed port means nothing is listening`() {
        val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }

        assertFailsWith<NothingListeningError> {
            val endpoint = ServiceEndpoint.Remote("http://127.0.0.1:$port", "t")
            HttpEventStream.open(endpoint, EventStreamRequest("/e", contract))
        }
    }
}
