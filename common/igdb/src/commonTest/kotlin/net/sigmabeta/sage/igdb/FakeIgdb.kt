package net.sigmabeta.sage.igdb

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

/** A scripted IGDB and Twitch over Ktor's [MockEngine], with a hand-driven clock and recorded sleeps. */
internal class FakeIgdb(private val games: (body: String) -> String = { "[]" }) {
    /** A failure to play instead of the next game queries' responses, oldest first. */
    sealed interface Failure {
        data class Status(val code: Int, val retryAfter: String? = null) : Failure

        data object Transport : Failure
    }

    val queries = mutableListOf<String>()
    val queryRequests = mutableListOf<HttpRequestData>()
    val tokenForms = mutableListOf<String>()
    val failures = ArrayDeque<Failure>()
    val sleeps = mutableListOf<Duration>()
    var tokenStatus = HttpStatusCode.OK
    var expiresInSeconds = 3600L
    var now: Instant = Instant.fromEpochSeconds(START_SECONDS)

    val clock = object : Clock {
        override fun now(): Instant = now
    }

    val httpClient = HttpClient(
        MockEngine { request ->
            val body = request.body.toByteArray().decodeToString()
            if (request.url.toString() == TOKEN_URL) {
                tokenForms += body
                val token = "token-${tokenForms.size}"
                respond("""{"access_token":"$token","expires_in":$expiresInSeconds}""", tokenStatus, JSON)
            } else {
                queries += body
                queryRequests += request
                when (val failure = failures.removeFirstOrNull()) {
                    null -> respond(games(body), HttpStatusCode.OK, JSON)

                    Failure.Transport -> throw IOException("connection reset")

                    is Failure.Status -> respond(
                        """{"message":"no"}""",
                        HttpStatusCode.fromValue(failure.code),
                        if (failure.retryAfter == null) JSON else headersOf(HttpHeaders.RetryAfter, failure.retryAfter),
                    )
                }
            }
        },
    )

    fun client(credentials: IgdbCredentials = IgdbCredentials("id", "secret")) =
        IgdbClient(credentials, httpClient, clock, sleep = { duration ->
            sleeps += duration
            now += duration
        })

    companion object {
        const val TOKEN_URL = "https://id.twitch.tv/oauth2/token"
        const val GAMES_URL = "https://api.igdb.com/v4/games"
        const val START_SECONDS = 1_000_000L
        val JSON = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
    }
}
