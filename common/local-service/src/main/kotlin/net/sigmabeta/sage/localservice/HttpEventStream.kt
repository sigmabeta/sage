package net.sigmabeta.sage.localservice

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.channels.Channels
import java.nio.channels.UnresolvedAddressException
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * What [HttpEventStream.open] asks for.
 *
 * @param path the request path and query, such as `/v1/events?since=3`.
 * @param contract the API version the response must carry.
 * @param headers extra request headers, such as `User-Agent`.
 * @param readTimeout how long a network stream may be silent before [EventStream.next] throws; no effect on a
 *        local stream.
 * @param connectTimeout how long a remote dial may take before [HttpEventStream.open] fails; no effect on a
 *        local stream. Must be from 1 to `Int.MAX_VALUE` milliseconds.
 * @param defaultEventName the name of a frame without an `event:` line (see [SseFrameParser]).
 * @param responseError turns a non-200 answer's status and body into the exception [HttpEventStream.open] throws.
 */
class EventStreamRequest(
    val path: String,
    val contract: ApiContract,
    val headers: Map<String, String> = emptyMap(),
    val readTimeout: Duration? = null,
    val connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT,
    val defaultEventName: String = SseFrameParser.DEFAULT_EVENT_NAME,
    val responseError: (status: Int, body: String) -> Exception = { status, body ->
        ServiceResponseError(decodeErrorBody(body, status))
    },
) {
    init {
        require(connectTimeout >= MIN_CONNECT_TIMEOUT && connectTimeout <= MAX_CONNECT_TIMEOUT) {
            "connectTimeout must be from 1 to ${Int.MAX_VALUE} ms, but was $connectTimeout"
        }
    }

    companion object {
        /**
         * How long a remote dial may take before [HttpEventStream.open] fails, unless [connectTimeout] says
         * otherwise.
         */
        val DEFAULT_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(10)

        private val MIN_CONNECT_TIMEOUT: Duration = Duration.ofMillis(1)
        private val MAX_CONNECT_TIMEOUT: Duration = Duration.ofMillis(Int.MAX_VALUE.toLong())
    }
}

/**
 * One open server-sent event stream, read on the calling thread: [next] blocks for the next frame and returns null
 * at the end of the stream; [close] (from any thread) ends it, unblocking [next].
 *
 * It speaks HTTP/1.1 over a plain socket rather than through an HTTP client, so a long-lived stream is read line
 * by line as it arrives (chunked or not) and a network stream can carry a read timeout.
 */
class HttpEventStream private constructor(
    private val input: InputStream,
    private val closer: AutoCloseable,
    defaultEventName: String,
) : EventStream {
    private val parser = SseFrameParser(defaultEventName)

    /** Changes how long a network stream may be silent before [next] throws. No effect on a local stream. */
    fun setReadTimeout(timeout: Duration) {
        (closer as? Socket)?.soTimeout = timeout.toMillis().toInt()
    }

    override fun next(): SseEvent? {
        var event: SseEvent? = null
        while (event == null) {
            val line = readLine(input) ?: break
            event = parser.feed(line)
        }
        return event
    }

    override fun close() {
        val _ = runCatching { closer.close() }
    }

    companion object {
        /**
         * Opens [request] on [endpoint]: dials it, sends the request (with the bearer token for a
         * [ServiceEndpoint.Remote]), then checks the status and the API version before returning. Nothing
         * listening throws [NothingListeningError]; a non-200 answer throws [EventStreamRequest.responseError];
         * a wrong version throws [ApiVersionError].
         */
        fun open(endpoint: ServiceEndpoint, request: EventStreamRequest): HttpEventStream =
            open(endpoint, request) { Socket() }

        internal fun open(
            endpoint: ServiceEndpoint,
            request: EventStreamRequest,
            socketFactory: () -> Socket,
        ): HttpEventStream {
            val connection = connect(endpoint, request, socketFactory)
            var opened = false
            try {
                connection.output.write(requestText(endpoint, request).toByteArray(StandardCharsets.UTF_8))
                connection.output.flush()
                val head = readHead(connection.input)
                val body = if (head.chunked) ChunkedInputStream(connection.input) else connection.input
                if (head.status != HTTP_OK) throw request.responseError(head.status, errorText(head, body))
                request.contract.check(head.headers[request.contract.versionHeader.lowercase()])
                opened = true
                return HttpEventStream(body, connection.closer, request.defaultEventName)
            } finally {
                if (!opened) {
                    val _ = runCatching { connection.closer.close() }
                }
            }
        }

        private const val HTTP_OK = 200
        private const val DEFAULT_HTTP_PORT = 80
        private const val CRLF = "\r\n"

        private class Connection(val input: InputStream, val output: OutputStream, val closer: AutoCloseable)

        private class Head(val status: Int, val headers: Map<String, String>) {
            val chunked: Boolean get() = headers["transfer-encoding"].equals("chunked", ignoreCase = true)
        }

        private fun connect(
            endpoint: ServiceEndpoint,
            request: EventStreamRequest,
            socketFactory: () -> Socket,
        ): Connection = try {
            when (endpoint) {
                is ServiceEndpoint.Local -> {
                    val channel = openUnixChannel(endpoint.socket)
                    Connection(Channels.newInputStream(channel), Channels.newOutputStream(channel), channel)
                }

                is ServiceEndpoint.Remote -> {
                    val uri = URI(endpoint.url)
                    val socket = socketFactory()
                    socket.connect(
                        InetSocketAddress(uri.host, if (uri.port < 0) DEFAULT_HTTP_PORT else uri.port),
                        request.connectTimeout.toMillis().toInt(),
                    )
                    request.readTimeout?.let { socket.soTimeout = it.toMillis().toInt() }
                    Connection(socket.getInputStream(), socket.getOutputStream(), socket)
                }
            }
        } catch (e: IOException) {
            throw mapDialError(endpoint, e)
        } catch (e: UnresolvedAddressException) {
            throw mapDialError(endpoint, e)
        }

        private fun requestText(endpoint: ServiceEndpoint, request: EventStreamRequest): String = buildString {
            append("GET ${request.path} HTTP/1.1$CRLF")
            val host = if (endpoint is ServiceEndpoint.Remote) URI(endpoint.url).authority else "localhost"
            append("Host: $host$CRLF")
            append("Accept: text/event-stream$CRLF")
            // The stream is the connection's only exchange; closing lets the service stop without waiting.
            append("Connection: close$CRLF")
            if (endpoint is ServiceEndpoint.Remote) append("Authorization: Bearer ${endpoint.token}$CRLF")
            request.headers.forEach { (name, value) -> append("$name: $value$CRLF") }
            append(CRLF)
        }

        private fun readHead(input: InputStream): Head {
            val statusLine = readLine(input) ?: throw IOException("the service closed the connection")
            val status = statusLine.split(" ").getOrNull(1)?.toIntOrNull()
                ?: throw IOException("not an HTTP response: $statusLine")
            val headers = generateSequence { readLine(input) }
                .takeWhile { it.isNotEmpty() }
                .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
            return Head(status, headers)
        }

        private fun errorText(head: Head, body: InputStream): String {
            val length = head.headers["content-length"]?.toIntOrNull()
            val bytes = if (length != null) readUpTo(body, length) else body.readBytes()
            return String(bytes, StandardCharsets.UTF_8)
        }
    }
}
