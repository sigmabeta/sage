package net.sigmabeta.sage.igdb

import io.ktor.client.HttpClient
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import net.sigmabeta.sage.connectivity.HttpException
import net.sigmabeta.sage.connectivity.parseRetryAfterMs

/**
 * The client's two HTTP calls over the app's [httpClient]. A non-2xx response throws [HttpException]
 * (with its `Retry-After`), whatever the client's own `expectSuccess`; transport failures propagate
 * as the engine throws them.
 */
internal class IgdbTransport(private val httpClient: HttpClient) {
    /** POSTs the IGDB query [body] as `text/plain` to [url] with [headers]; returns the response text. */
    suspend fun postQuery(url: String, headers: Map<String, String>, body: String): String {
        val response = httpClient.post(url) {
            expectSuccess = false
            headers.forEach { (name, value) -> header(name, value) }
            setBody(TextContent(body, ContentType.Text.Plain))
        }
        return response.textOrThrow(url)
    }

    /** POSTs the form-encoded [fields] to [url]; returns the response text. */
    suspend fun postForm(url: String, fields: Map<String, String>): String {
        val response = httpClient.submitForm(
            url = url,
            formParameters = parameters { fields.forEach { (name, value) -> append(name, value) } },
        ) {
            expectSuccess = false
        }
        return response.textOrThrow(url)
    }

    private suspend fun HttpResponse.textOrThrow(url: String): String {
        val payload = bodyAsText()
        if (!status.isSuccess()) {
            throw HttpException(
                code = status.value,
                message = "Request to $url failed: ${status.value}: ${payload.take(MAX_ERROR_BODY_CHARS)}",
                retryAfterMs = parseRetryAfterMs(headers[HttpHeaders.RetryAfter]),
            )
        }
        return payload
    }

    private companion object {
        // Error bodies are short JSON messages; the cap keeps a misbehaving proxy's page out of logs.
        const val MAX_ERROR_BODY_CHARS = 500
    }
}
