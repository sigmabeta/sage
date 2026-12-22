// Wire and file text reads closer to the real bytes with its escapes visible.
@file:Suppress("StringShouldBeRawString")

package net.sigmabeta.sage.influx

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JdkInfluxWriterTest {
    private class Received(
        val method: String,
        val query: String,
        val auth: String?,
        val type: String?,
        val body: String,
    )

    private val received = mutableListOf<Received>()
    private var status = 204
    private var answer = ""
    private val loopback = InetSocketAddress(InetAddress.getLoopbackAddress(), 0)
    private val server: HttpServer = HttpServer.create(loopback, 0).apply {
        createContext("/api/v2/write") { exchange ->
            received += Received(
                method = exchange.requestMethod,
                query = exchange.requestURI.rawQuery,
                auth = exchange.requestHeaders.getFirst("Authorization"),
                type = exchange.requestHeaders.getFirst("Content-Type"),
                body = exchange.requestBody.readBytes().toString(Charsets.UTF_8),
            )
            val bytes = answer.toByteArray()
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val dir: Path = Files.createTempDirectory("influx-test")
    private val tokenFile: Path = dir.resolve("token")
    private val url = "http://127.0.0.1:${server.address.port}"

    @AfterTest
    fun stop() {
        server.stop(0)
    }

    private fun writer(target: String = url) = JdkInfluxWriter(InfluxDestination(target, "org", "bucket"), tokenFile)

    @Test
    fun `a write posts the body with the token from the file`() {
        Files.writeString(tokenFile, "  secret-token\n")

        val outcome = writer().write(listOf("m v=1i 1", "m v=2i 2"))

        assertEquals(WriteOutcome.Sent, outcome)
        val request = received.single()
        assertEquals("POST", request.method)
        assertEquals("org=org&bucket=bucket&precision=ns", request.query)
        assertEquals("Token secret-token", request.auth)
        assertEquals("text/plain; charset=utf-8", request.type)
        assertEquals("m v=1i 1\nm v=2i 2", request.body)
    }

    @Test
    fun `the token is read again at every write`() {
        Files.writeString(tokenFile, "one")
        val writer = writer()
        writer.write("m v=1i 1")
        Files.writeString(tokenFile, "two")
        writer.write("m v=1i 1")

        assertEquals(listOf("Token one", "Token two"), received.map { it.auth })
    }

    @Test
    fun `a missing or blank token file sends nothing`() {
        val missing = writer().write("m v=1i 1")
        Files.writeString(tokenFile, " \n")
        val blank = writer().write("m v=1i 1")

        assertEquals(
            WriteOutcome.Failed("cannot read the token file $tokenFile", kind = WriteFailureKind.TokenUnreadable),
            missing,
        )
        assertEquals(missing, blank)
        assertTrue(received.isEmpty())
        assertNull(readInfluxToken(tokenFile))
    }

    @Test
    fun `an unreadable token file fails with the token kind`() {
        val outcome = writer().write("m v=1i 1") as WriteOutcome.Failed

        assertEquals(WriteFailureKind.TokenUnreadable, outcome.kind)
    }

    @Test
    fun `a rejected write reports the status and the start of the answer`() {
        Files.writeString(tokenFile, "secret-token")
        status = 400
        answer = "  " + "x".repeat(600)

        val outcome = writer().write("bad line") as WriteOutcome.Failed

        assertEquals("HTTP 400", outcome.reason)
        assertEquals(400, outcome.status)
        assertEquals("x".repeat(498), outcome.detail)
        assertEquals(WriteFailureKind.Rejected, outcome.kind)
    }

    @Test
    fun `a failed connection names neither the token nor the address`() {
        Files.writeString(tokenFile, "secret-token")
        val closedPort = ServerSocket(0, 0, InetAddress.getLoopbackAddress()).use { it.localPort }

        val outcome = writer("http://127.0.0.1:$closedPort").write("m v=1i 1") as WriteOutcome.Failed

        assertFalse("secret-token" in outcome.reason)
        assertFalse("127.0.0.1" in outcome.reason)
        assertFalse("$closedPort" in outcome.reason)
        assertNull(outcome.status)
        assertEquals(WriteFailureKind.Transport, outcome.kind)
    }

    @Test
    fun `a failed outcome defaults to the transport kind`() {
        assertEquals(WriteFailureKind.Transport, WriteOutcome.Failed("boom").kind)
    }

    @Test
    fun `the endpoint carries no token`() {
        Files.writeString(tokenFile, "secret-token")

        assertEquals("$url/api/v2/write?org=org&bucket=bucket&precision=ns", writer().endpoint.toString())
    }
}
