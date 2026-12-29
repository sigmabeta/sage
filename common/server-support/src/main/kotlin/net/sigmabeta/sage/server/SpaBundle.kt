package net.sigmabeta.sage.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.charset
import io.ktor.http.content.OutgoingContent
import io.ktor.http.defaultForFilePath
import io.ktor.http.withCharset
import io.ktor.server.request.httpMethod
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.head
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A single-page web bundle: [source] holds the files, [assets] says which paths are files, and
 * [indexName] is the shell served for every other path that is not a file in the bundle.
 *
 * [revalidateAssets] names the files, and the shell, whose names never change but whose content
 * changes with a deployment; they are served with `Cache-Control: no-cache`. It defaults to
 * [DEFAULT_REVALIDATE_ASSETS] plus [indexName]. The server sends no validators, so `no-cache` means
 * a full download each time.
 *
 * [missingBundle] is sent for an app route when the bundle has no shell, so an operator learns that
 * the bundle was never installed.
 */
class SpaBundle(
    val source: StaticSource,
    val assets: AssetRule,
    val missingBundle: MissingBundleResponse,
    val indexName: String = "index.html",
    val revalidateAssets: Set<String> = DEFAULT_REVALIDATE_ASSETS + indexName,
) {
    companion object {
        /** Assets whose names never change but whose content changes with a deployment. */
        val DEFAULT_REVALIDATE_ASSETS: Set<String> = setOf("telemetry-config.js", "build-info.js")
    }
}

/** The whole answer to an app route when the bundle has no shell; HEAD gets it without the [body]. */
class MissingBundleResponse(
    val status: HttpStatusCode,
    val contentType: ContentType,
    val body: String,
)

private const val TAIL = "path"
private const val NO_CACHE = "no-cache"

/**
 * Serves [bundle] for GET and HEAD requests below this route. Other methods are not handled, so
 * Ktor answers them itself (404 or 405).
 *
 * - A path naming a file in the bundle gets the file, typed from its name; `Cache-Control: no-cache`
 *   is added when the file is one of [SpaBundle.revalidateAssets].
 * - A path that is an asset by [SpaBundle.assets] but is not in the bundle is a 404, never the
 *   shell: HTML sent for a script URL fails far from its cause.
 * - Any other path gets the shell, also with `Cache-Control: no-cache` when [SpaBundle.indexName]
 *   is in [SpaBundle.revalidateAssets], or [SpaBundle.missingBundle] when the bundle has none.
 * - A path with a `..` segment, a backslash or a NUL byte is a 404 whatever it names.
 * - 404s and [SpaBundle.missingBundle] never get the header.
 *
 * Install [apiNotFound] too, in the same routing block, so unknown API paths do not reach the shell.
 */
fun Route.spaBundle(bundle: SpaBundle) {
    for (path in listOf("/", "/{$TAIL...}")) {
        get(path) { serve(bundle) }
        head(path) { serve(bundle) }
    }
}

private suspend fun RoutingContext.serve(bundle: SpaBundle) {
    val segments = call.parameters.getAll(TAIL).orEmpty()
    val clean = cleanSegments(segments)
    if (clean == null) {
        call.respondText("Not found", status = HttpStatusCode.NotFound)
        return
    }
    val path = clean.joinToString("/")
    val file = if (path.isEmpty()) null else bundle.readOffRequestThread(path)
    when {
        file != null -> respondFile(
            bytes = file,
            type = ContentType.defaultForFilePath(path),
            revalidate = path in bundle.revalidateAssets
        )

        path.isNotEmpty() && bundle.assets.isAsset(path) ->
            call.respondText("Not found", status = HttpStatusCode.NotFound)

        else -> respondShell(bundle)
    }
}

/** Reading is blocking, so it must not hold the thread that serves requests. */
private suspend fun SpaBundle.readOffRequestThread(path: String): ByteArray? =
    withContext(Dispatchers.IO) { source.read(path) }

/** Sends [bytes]; for HEAD the same status and headers go out without the body. */
private suspend fun RoutingContext.respondFile(
    bytes: ByteArray,
    type: ContentType,
    status: HttpStatusCode = HttpStatusCode.OK,
    revalidate: Boolean = false,
) {
    if (revalidate) call.response.headers.append(HttpHeaders.CacheControl, NO_CACHE)
    if (call.request.httpMethod == HttpMethod.Head) {
        call.respond(
            object : OutgoingContent.NoContent() {
                override val status = status
                override val contentType = type
                override val contentLength = bytes.size.toLong()
            },
        )
    } else {
        call.respondBytes(bytes, type, status)
    }
}

private suspend fun RoutingContext.respondShell(bundle: SpaBundle) {
    val shell = bundle.readOffRequestThread(bundle.indexName)
    if (shell == null) {
        val missing = bundle.missingBundle
        // Sent as UTF-8, and says so, unless the app's type names a charset.
        val type = if (missing.contentType.charset() == null && missing.contentType.match(ContentType.Text.Any)) {
            missing.contentType.withCharset(Charsets.UTF_8)
        } else {
            missing.contentType
        }
        respondFile(missing.body.toByteArray(type.charset() ?: Charsets.UTF_8), type, missing.status)
    } else {
        respondFile(
            bytes = shell,
            type = ContentType.Text.Html,
            revalidate = bundle.indexName in bundle.revalidateAssets
        )
    }
}

/**
 * The request's segments without empty and `.` ones, or null when any segment could reach outside
 * the bundle: `..`, or one holding a path separator or NUL.
 */
private fun cleanSegments(segments: List<String>): List<String>? {
    val kept = segments.filter { it.isNotEmpty() && it != "." }
    return kept.takeIf { list ->
        list.none { it == ".." || it.any { c -> c == '\\' || c == '/' || c == '\u0000' } }
    }
}
