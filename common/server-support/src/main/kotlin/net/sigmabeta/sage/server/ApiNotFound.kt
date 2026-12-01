package net.sigmabeta.sage.server

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.route

/**
 * Answers every request under [prefix], whatever its method, with a 404 whose JSON body is
 * [notFoundBody]. Without it the shell would answer an unknown API path with a 200 page, and the
 * browser would report a decode failure instead of "not found".
 *
 * The boundary is the path segment: `/api` and `/api/...` are API paths, `/apix` is not. Matching
 * is case-sensitive. Real routes registered under [prefix] still win, because Ktor prefers the more
 * specific route; install this in the same routing block as [spaBundle].
 *
 * [notFoundBody] is the app's own error document, already serialised (for example
 * `{"error":"Not found"}`).
 */
fun Route.apiNotFound(notFoundBody: String, prefix: String = "/api") {
    val respond: suspend RoutingContext.() -> Unit = {
        call.respondText(notFoundBody, ContentType.Application.Json, HttpStatusCode.NotFound)
    }
    route(prefix) {
        handle(respond)
        route("{...}") { handle(respond) }
    }
}
