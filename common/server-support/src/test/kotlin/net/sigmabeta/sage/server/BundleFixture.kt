package net.sigmabeta.sage.server

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

internal const val SHELL = "<html>shell-marker</html>"
internal const val SECRET = "outside-the-bundle-secret"
internal const val API_NOT_FOUND = """{"error":"Not found"}"""
internal const val MISSING_BUNDLE = "No web bundle is installed."

/** A temp directory holding a bundle root (`root`) and a sibling file outside it (`secret.txt`). */
internal class BundleDir {
    val base: Path = Files.createTempDirectory("bundle-test")
    val root: Path = base.resolve("root").also { it.createDirectories() }
    val secret: Path = base.resolve("secret.txt").also { it.writeText(SECRET) }

    fun write(relative: String, text: String) {
        val file = root.resolve(relative)
        file.parent.createDirectories()
        file.writeText(text)
    }

    fun withShell(): BundleDir = also { write("index.html", SHELL) }

    fun delete() = base.toFile().deleteRecursively()
}

internal val extensionRule = AssetRules.extensions("js", "mjs", "wasm", "css", "png", "json", "map")

internal fun bundleFor(
    source: StaticSource,
    rule: AssetRule = extensionRule,
    revalidateAssets: Set<String>? = null,
) = if (revalidateAssets == null) {
    SpaBundle(
        source = source,
        assets = rule,
        missingBundle = MissingBundleResponse(
            status = HttpStatusCode.ServiceUnavailable,
            contentType = ContentType.Text.Plain,
            body = MISSING_BUNDLE,
        ),
    )
} else {
    SpaBundle(
        source = source,
        assets = rule,
        missingBundle = MissingBundleResponse(
            status = HttpStatusCode.ServiceUnavailable,
            contentType = ContentType.Text.Plain,
            body = MISSING_BUNDLE,
        ),
        revalidateAssets = revalidateAssets,
    )
}

/** Runs [block] against a server mounting the API 404 and the bundle over [dir], then cleans up. */
internal fun withBundle(
    dir: BundleDir,
    source: StaticSource = DirectorySource(dir.root),
    rule: AssetRule = extensionRule,
    revalidateAssets: Set<String>? = null,
    extra: Application.() -> Unit = {},
    block: suspend ApplicationTestBuilder.() -> Unit,
) {
    try {
        testApplication {
            application {
                extra()
                routing {
                    get("/api/health") { call.respondText("""{"ok":true}""", ContentType.Application.Json) }
                    apiNotFound(API_NOT_FOUND)
                    spaBundle(bundleFor(source, rule, revalidateAssets))
                }
            }
            block()
        }
    } finally {
        dir.delete()
    }
}
