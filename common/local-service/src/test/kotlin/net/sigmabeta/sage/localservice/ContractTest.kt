// Wire and file text reads closer to the real bytes with its escapes visible.
@file:Suppress("StringShouldBeRawString")

package net.sigmabeta.sage.localservice

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.UnixSocketCapability
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.utils.io.InternalAPI
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.net.ConnectException
import java.nio.file.NoSuchFileException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ContractTest {
    private val contract = ApiContract(versionHeader = "My-App-Api-Version")

    @Test
    fun `the contract accepts only its version`() {
        contract.check("1")

        val wrong = assertFailsWith<ApiVersionError> { contract.check("2") }
        assertEquals("the service speaks API version 2; this program speaks version 1", wrong.message)
        val missing = assertFailsWith<ApiVersionError> { ApiContract("H", "3", "the daemon").check(null) }
        assertEquals("the daemon speaks API version unknown; this program speaks version 3", missing.message)
        assertEquals("", missing.serviceVersion)
        assertEquals("3", missing.clientVersion)
    }

    @Test
    fun `a remote request carries the bearer token and the full URL`() = runBlocking {
        var seen: Pair<String, String?>? = null
        val client = HttpClient(
            MockEngine { request ->
                seen = request.url.toString() to request.headers[HttpHeaders.Authorization]
                respond("{}", headers = headersOf("My-App-Api-Version", "1"))
            },
        )

        val response = client.get { target(ServiceEndpoint.Remote("http://host:9000/", "tok"), "/v1/status") }
        response.requireApiVersion(contract)

        assertEquals("http://host:9000/v1/status" to "Bearer tok", seen)
    }

    @Test
    fun `a response with the wrong version is refused`() {
        runBlocking {
            val client = HttpClient(MockEngine { respond("{}", headers = headersOf("My-App-Api-Version", "9")) })
            val response = client.get { target(ServiceEndpoint.Remote("http://host", "t"), "/x") }

            assertFailsWith<ApiVersionError> { response.requireApiVersion(contract) }
        }
    }

    // Ktor exposes a request's capabilities only through internal API; reading one back is the only check here.
    @OptIn(InternalAPI::class)
    @Test
    fun `a local request goes over the Unix socket without credentials`() {
        val builder = HttpRequestBuilder()
        builder.target(ServiceEndpoint.Local("/run/app.sock"), "/v1/status")

        assertEquals("http://localhost/v1/status", builder.url.buildString())
        assertEquals("/run/app.sock", builder.getCapabilityOrNull(UnixSocketCapability)?.path)
        assertNull(builder.headers[HttpHeaders.Authorization])
    }

    @Test
    fun `endpoints name where they are and never the token`() {
        val remote = ServiceEndpoint.Remote("http://host:1", "secret")

        assertEquals("http://host:1", remote.where)
        assertFalse("secret" in remote.toString())
        assertEquals("/run/s", ServiceEndpoint.Local("/run/s").where)
        assertEquals(remote, ServiceEndpoint.Remote("http://host:1", "secret"))
    }

    @Test
    fun `dialable hosts are bare http URLs`() {
        assertEquals("host", ServiceEndpoint.Remote.dialableHost("http://host:9000"))
        assertEquals("host", ServiceEndpoint.Remote.dialableHost("http://host/"))
        listOf("https://host", "http://host/path", "http://host?q=1", "http://host#f", "not a url", "")
            .forEach { assertNull(ServiceEndpoint.Remote.dialableHost(it), it) }
    }

    @Test
    fun `dialable hosts keep only a port from 1 to 65535`() {
        assertEquals("host", ServiceEndpoint.Remote.dialableHost("http://host:1"))
        assertEquals("host", ServiceEndpoint.Remote.dialableHost("http://host:65535"))
        listOf("http://host:0", "http://host:65536", "http://host:70000", "http://host:99999")
            .forEach { assertNull(ServiceEndpoint.Remote.dialableHost(it), it) }
    }

    @Test
    fun `dial failures that mean nothing is listening`() {
        val local = ServiceEndpoint.Local("/run/s")
        val nothing = listOf(
            ConnectException("x"),
            NoSuchFileException("/run/s"),
            IOException("connect failed: No such file or directory"),
            IOException("wrapped", IOException("Connection refused")),
            IOException("Not a socket"),
        )
        nothing.forEach { error ->
            assertTrue(isNothingListening(error), "$error")
            val mapped = mapDialError(local, error)
            assertEquals("nothing is listening at /run/s", mapped.message)
            assertSame(error, mapped.cause)
        }

        val other = IOException("Permission denied")
        assertFalse(isNothingListening(other))
        assertSame(other, mapDialError(local, other))
    }

    @Test
    fun `error bodies decode their code and message and keep their fields`() {
        val body = decodeErrorBody("{\"code\":3,\"message\":\"busy\",\"active_run\":\"r1\"}", 409)

        assertEquals(409, body.status)
        assertEquals(3, body.code)
        assertEquals("busy", body.message)
        assertEquals(JsonPrimitive("r1"), body.fields?.get("active_run"))
    }

    @Test
    fun `an error body without a code is code 1 and anything else is its trimmed text`() {
        assertEquals(ErrorBody(500, 1, "oops", null), decodeErrorBody("  oops\n", 500))
        assertEquals(1, decodeErrorBody("{\"message\":\"m\"}", 400).code)
        assertEquals("[1]", decodeErrorBody("[1]", 400).message)
        assertEquals("{\"code\":2}", decodeErrorBody("{\"code\":2}", 400).message)

        val error = ServiceResponseError(decodeErrorBody("{\"code\":4,\"message\":\"no\"}", 403))
        assertEquals("no", error.message)
        assertEquals(403, error.status)
        assertEquals(4, error.code)
    }
}
