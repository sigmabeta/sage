import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/** A server on the loopback interface that answers 404 and records what it was asked. */
class RecordingServer : AutoCloseable {
    class Request(val method: String, val path: String, val credentials: String?)

    private val recorded = CopyOnWriteArrayList<Request>()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            val authorization = exchange.requestHeaders.getFirst("Authorization")
            recorded += Request(
                exchange.requestMethod,
                exchange.requestURI.path,
                authorization?.removePrefix("Basic ")?.let { String(Base64.getDecoder().decode(it)) },
            )
            exchange.requestBody.readAllBytes()
            exchange.sendResponseHeaders(if (exchange.requestMethod == "PUT") OK else NOT_FOUND, -1)
            exchange.close()
        }
        start()
    }

    val url: String get() = "http://127.0.0.1:${server.address.port}/"
    val requests: List<Request> get() = recorded

    override fun close() = server.stop(0)

    private companion object {
        const val OK = 200
        const val NOT_FOUND = 404
    }
}
