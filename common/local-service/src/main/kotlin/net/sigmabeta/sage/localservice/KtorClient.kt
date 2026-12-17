package net.sigmabeta.sage.localservice

import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.unixSocket
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders

/**
 * Points this request at [path] on [endpoint]: over the Unix socket for [ServiceEndpoint.Local] (the client's
 * engine must support Unix sockets, as CIO does), with the bearer token for [ServiceEndpoint.Remote].
 */
fun HttpRequestBuilder.target(endpoint: ServiceEndpoint, path: String) {
    url(endpoint.urlOf(path))
    when (endpoint) {
        is ServiceEndpoint.Local -> unixSocket(endpoint.socket)
        is ServiceEndpoint.Remote -> header(HttpHeaders.Authorization, "Bearer ${endpoint.token}")
    }
}

/** Throws [ApiVersionError] unless this response carries [contract]'s version; returns the response otherwise. */
fun HttpResponse.requireApiVersion(contract: ApiContract): HttpResponse {
    contract.check(headers[contract.versionHeader])
    return this
}
