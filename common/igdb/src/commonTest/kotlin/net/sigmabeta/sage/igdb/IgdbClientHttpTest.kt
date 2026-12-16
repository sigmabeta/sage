package net.sigmabeta.sage.igdb

import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import net.sigmabeta.sage.connectivity.HttpException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class IgdbClientHttpTest {
    private val ys = """[{"id":3,"name":"Ys","slug":"ys"}]"""

    @Test
    fun `queries carry the client id, bearer token and a plain-text body`() = runTest {
        val igdb = FakeIgdb { ys }
        igdb.client(IgdbCredentials("my-id", "my-secret")).findGame("Ys")
        val request = igdb.queryRequests.single()
        assertEquals(FakeIgdb.GAMES_URL, request.url.toString())
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("my-id", request.headers["Client-ID"])
        assertEquals("Bearer token-1", request.headers[HttpHeaders.Authorization])
        assertEquals("text/plain", request.body.contentType?.withoutParameters()?.toString())
        assertEquals(
            "fields id,name,slug,first_release_date,platforms.abbreviation,platforms.name,game_type," +
                "version_parent,total_rating_count,cover.image_id,alternative_names.name; " +
                "search \"Ys\"; limit 20;",
            request.body.toByteArray().decodeToString(),
        )
    }

    @Test
    fun `the token comes from the client-credentials grant`() = runTest {
        val igdb = FakeIgdb { ys }
        igdb.client(IgdbCredentials("my-id", "my-secret")).findGame("Ys")
        assertEquals(
            listOf("client_id=my-id&client_secret=my-secret&grant_type=client_credentials"),
            igdb.tokenForms,
        )
    }

    @Test
    fun `the token is reused until a minute before it expires`() = runTest {
        val igdb = FakeIgdb { ys }.apply { expiresInSeconds = 600 }
        val client = igdb.client()
        client.findGame("Ys")
        igdb.now += 8.minutes + 59.seconds
        client.findGame("Ys")
        assertEquals(1, igdb.tokenForms.size)
        igdb.now += 1.seconds
        client.findGame("Ys")
        assertEquals(2, igdb.tokenForms.size)
        assertEquals("Bearer token-2", igdb.queryRequests.last().headers[HttpHeaders.Authorization])
    }

    @Test
    fun `requests are spaced to the rate limit`() = runTest {
        val igdb = FakeIgdb { ys }
        val client = igdb.client()
        client.findGame("Ys")
        igdb.now += 100.milliseconds
        client.findGame("Ys")
        assertEquals(listOf(200.milliseconds), igdb.sleeps)
    }

    @Test
    fun `retries transport failures and reuses the token`() = runTest {
        val igdb = FakeIgdb { ys }
        igdb.failures += listOf(FakeIgdb.Failure.Transport, FakeIgdb.Failure.Transport)
        val client = igdb.client()
        assertEquals("3", client.findGame("Ys")?.id)
        assertEquals("3", client.findGame("Ys")?.id)
        assertEquals(1, igdb.tokenForms.size)
        assertEquals(listOf(2.seconds, 2.seconds), igdb.sleeps.take(2))
    }

    @Test
    fun `gives up after three attempts with the last failure`() = runTest {
        val igdb = FakeIgdb { ys }
        igdb.failures += List(3) { FakeIgdb.Failure.Status(503) }
        val error = assertFailsWith<HttpException> { igdb.client().findGame("Ys") }
        assertEquals(503, error.code)
        assertEquals(3, igdb.queries.size)
    }

    @Test
    fun `gives up on transport failures with an IOException`() = runTest {
        val igdb = FakeIgdb { ys }
        igdb.failures += List(3) { FakeIgdb.Failure.Transport }
        assertFailsWith<IOException> { igdb.client().findGame("Ys") }
        assertEquals(3, igdb.queries.size)
    }

    @Test
    fun `retries rate limiting and server errors`() = runTest {
        val igdb = FakeIgdb { ys }
        igdb.failures += listOf(FakeIgdb.Failure.Status(429), FakeIgdb.Failure.Status(502))
        assertEquals("3", igdb.client().findGame("Ys")?.id)
        assertEquals(3, igdb.queries.size)
    }

    @Test
    fun `a longer Retry-After is honoured, up to a minute`() = runTest {
        val igdb = FakeIgdb { ys }
        igdb.failures += listOf(
            FakeIgdb.Failure.Status(429, retryAfter = "7"),
            FakeIgdb.Failure.Status(429, retryAfter = "3600"),
        )
        igdb.client().findGame("Ys")
        assertEquals(listOf(7.seconds, 1.minutes), igdb.sleeps)
    }

    @Test
    fun `a client error is not retried`() = runTest {
        val igdb = FakeIgdb { ys }
        igdb.failures += FakeIgdb.Failure.Status(400)
        val error = assertFailsWith<HttpException> { igdb.client().findGame("Ys") }
        assertEquals(400, error.code)
        assertEquals(1, igdb.queries.size)
    }

    @Test
    fun `a 401 drops the cached token and fetches a new one`() = runTest {
        val igdb = FakeIgdb { ys }
        igdb.failures += FakeIgdb.Failure.Status(401)
        assertEquals("3", igdb.client().findGame("Ys")?.id)
        assertEquals(2, igdb.tokenForms.size)
        assertEquals("Bearer token-2", igdb.queryRequests.last().headers[HttpHeaders.Authorization])
    }

    @Test
    fun `rejected credentials fail without retrying`() = runTest {
        val igdb = FakeIgdb { ys }.apply { tokenStatus = HttpStatusCode.Forbidden }
        val error = assertFailsWith<HttpException> { igdb.client().findGame("Ys") }
        assertEquals(403, error.code)
        assertEquals(1, igdb.tokenForms.size)
        assertTrue(igdb.queries.isEmpty())
        assertTrue("secret" !in error.message.orEmpty())
    }

    @Test
    fun `concurrent lookups share one token and stay spaced`() = runTest {
        val igdb = FakeIgdb { ys }
        val client = igdb.client()
        List(4) { async { client.findGame("Ys") } }.awaitAll()
        assertEquals(1, igdb.tokenForms.size)
        assertEquals(List(3) { 300.milliseconds }, igdb.sleeps)
    }
}
