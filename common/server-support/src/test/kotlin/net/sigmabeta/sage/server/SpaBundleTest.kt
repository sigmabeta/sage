package net.sigmabeta.sage.server

import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.head
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpaBundleTest {
    private fun HttpResponse.type() = contentType()?.withoutParameters()

    @Test
    fun `the root and app routes get the shell`() {
        val dir = BundleDir().withShell()
        withBundle(dir) {
            for (path in listOf("/", "/library/game/42", "/artists/42/tracks")) {
                val response = client.get(path)
                assertEquals(HttpStatusCode.OK, response.status, path)
                assertEquals(ContentType.Text.Html, response.type(), path)
                assertEquals(SHELL, response.bodyAsText(), path)
            }
        }
    }

    @Test
    fun `an existing asset is served as itself with its type`() {
        val dir = BundleDir().withShell()
        dir.write("app.js", "console.log('bundle')")
        dir.write("wasm/engine.wasm", "wasm-bytes")
        dir.write("nested/style.css", "body{}")
        withBundle(dir) {
            val js = client.get("/app.js")
            assertEquals(HttpStatusCode.OK, js.status)
            assertEquals("console.log('bundle')", js.bodyAsText())

            val wasm = client.get("/wasm/engine.wasm")
            assertEquals("wasm-bytes", wasm.bodyAsText())
            assertEquals(ContentType("application", "wasm"), wasm.type())

            assertEquals(ContentType.Text.CSS, client.get("/nested/style.css").type())
        }
    }

    @Test
    fun `a file with an extension outside the rule is still served when it exists`() {
        val dir = BundleDir().withShell()
        dir.write("notes.xyz", "plain notes")
        withBundle(dir) {
            val response = client.get("/notes.xyz")
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("plain notes", response.bodyAsText())
        }
    }

    @Test
    fun `a missing asset is a real 404, never the shell`() {
        val dir = BundleDir().withShell()
        withBundle(dir) {
            for (path in listOf("/missing.js", "/deep/missing.wasm", "/MISSING.JS", "/favicon.png", "/app.js.map")) {
                val response = client.get(path)
                assertEquals(HttpStatusCode.NotFound, response.status, path)
                assertFalse(response.bodyAsText().contains("shell-marker"), path)
            }
        }
    }

    @Test
    fun `a content id with a dot falls back to the shell`() {
        val dir = BundleDir().withShell()
        withBundle(dir) {
            for (path in listOf("/item/v1.2.3", "/item/some.id", "/item/abc.", "/track/a.b/detail", "/data.xyz")) {
                val response = client.get(path)
                assertEquals(HttpStatusCode.OK, response.status, path)
                assertEquals(SHELL, response.bodyAsText(), path)
            }
        }
    }

    @Test
    fun `the asset rule is the caller's`() {
        val dir = BundleDir().withShell()
        val underAssets = AssetRules.directories("assets")
        withBundle(dir, rule = AssetRules.any(extensionRule, underAssets)) {
            assertEquals(HttpStatusCode.NotFound, client.get("/assets/missing").status)
            assertEquals(HttpStatusCode.NotFound, client.get("/assets").status)
            assertEquals(HttpStatusCode.NotFound, client.get("/x/missing.js").status)
            assertEquals(HttpStatusCode.OK, client.get("/assetsx/missing").status)
            assertEquals(HttpStatusCode.OK, client.get("/x/assets/missing").status)
        }
    }

    @Test
    fun `without a bundle an app route is 503 and a missing asset is 404`() {
        val dir = BundleDir()
        withBundle(dir) {
            for (path in listOf("/", "/library/game/42")) {
                val response = client.get(path)
                assertEquals(HttpStatusCode.ServiceUnavailable, response.status, path)
                assertEquals(MISSING_BUNDLE, response.bodyAsText(), path)
            }
            assertEquals(HttpStatusCode.NotFound, client.get("/missing.js").status)
        }
    }

    @Test
    fun `the whole missing-bundle response is the app's`() {
        val missing = MissingBundleResponse(
            status = HttpStatusCode.NotFound,
            contentType = ContentType.Application.Json,
            body = """{"error":"niet geïnstalleerd"}""",
        )
        testApplication {
            routing {
                spaBundle(SpaBundle(DirectorySource(BundleDir().root), extensionRule, missing))
            }
            val get = client.get("/library/game/42")
            assertEquals(HttpStatusCode.NotFound, get.status)
            assertEquals(ContentType.Application.Json, get.type())
            assertEquals("""{"error":"niet geïnstalleerd"}""", get.bodyAsText(Charsets.UTF_8))

            val head = client.head("/library/game/42")
            assertEquals(HttpStatusCode.NotFound, head.status)
            assertEquals(ContentType.Application.Json, head.type())
            assertEquals("", head.bodyAsText())
        }
    }

    @Test
    fun `an existing asset is served even when the shell is missing`() {
        val dir = BundleDir()
        dir.write("app.js", "x")
        withBundle(dir) {
            assertEquals(HttpStatusCode.OK, client.get("/app.js").status)
        }
    }

    @Test
    fun `HEAD answers like GET without a body`() {
        val dir = BundleDir().withShell()
        dir.write("app.js", "console.log('bundle')")
        withBundle(dir) {
            val shell = client.head("/library/game/42")
            assertEquals(HttpStatusCode.OK, shell.status)
            assertEquals(ContentType.Text.Html, shell.type())
            assertEquals("", shell.bodyAsText())

            val asset = client.head("/app.js")
            assertEquals(HttpStatusCode.OK, asset.status)
            assertEquals("", asset.bodyAsText())

            assertEquals(HttpStatusCode.NotFound, client.head("/missing.js").status)
        }
    }

    @Test
    fun `HEAD without a bundle is 503`() {
        withBundle(BundleDir()) {
            assertEquals(HttpStatusCode.ServiceUnavailable, client.head("/some/route").status)
        }
    }

    @Test
    fun `revalidated assets and the shell are served no-cache for GET and HEAD, others without`() {
        val dir = BundleDir().withShell()
        dir.write("telemetry-config.js", "globalThis.sageTelemetry = {};")
        dir.write("build-info.js", "globalThis.sageBuildInfo = {};")
        dir.write("app.js", "console.log('bundle')")
        withBundle(dir) {
            for (path in listOf("/telemetry-config.js", "/build-info.js", "/index.html", "/", "/library/game/42")) {
                val get = client.get(path)
                assertEquals(HttpStatusCode.OK, get.status, path)
                assertEquals("no-cache", get.headers[HttpHeaders.CacheControl], "GET $path")

                val head = client.head(path)
                assertEquals(HttpStatusCode.OK, head.status, "HEAD $path")
                assertEquals("no-cache", head.headers[HttpHeaders.CacheControl], "HEAD $path")
                assertEquals("", head.bodyAsText(), "HEAD $path")
            }
            for (path in listOf("/app.js")) {
                assertEquals(null, client.get(path).headers[HttpHeaders.CacheControl], "GET $path")
                assertEquals(null, client.head(path).headers[HttpHeaders.CacheControl], "HEAD $path")
            }
        }
    }

    @Test
    fun `the revalidated assets are the caller's`() {
        val dir = BundleDir().withShell()
        dir.write("custom.json", "{}")
        dir.write("telemetry-config.js", "globalThis.sageTelemetry = {};")
        withBundle(dir, revalidateAssets = setOf("custom.json", "index.html")) {
            assertEquals("no-cache", client.get("/custom.json").headers[HttpHeaders.CacheControl])
            assertEquals("no-cache", client.get("/index.html").headers[HttpHeaders.CacheControl])
            assertEquals("no-cache", client.get("/library/game/42").headers[HttpHeaders.CacheControl])
            assertEquals(null, client.get("/telemetry-config.js").headers[HttpHeaders.CacheControl])
        }
    }

    @Test
    fun `404s and a missing bundle carry no cache header`() {
        val dir = BundleDir().withShell()
        withBundle(dir) {
            for (path in listOf("/missing.js", "/telemetry-config.js")) {
                val get = client.get(path)
                assertEquals(HttpStatusCode.NotFound, get.status, path)
                assertEquals(null, get.headers[HttpHeaders.CacheControl], "GET $path")
                val head = client.head(path)
                assertEquals(HttpStatusCode.NotFound, head.status, "HEAD $path")
                assertEquals(null, head.headers[HttpHeaders.CacheControl], "HEAD $path")
            }
        }
        val emptyDir = BundleDir()
        withBundle(emptyDir) {
            for (path in listOf("/", "/library/game/42")) {
                val get = client.get(path)
                assertEquals(HttpStatusCode.ServiceUnavailable, get.status, path)
                assertEquals(null, get.headers[HttpHeaders.CacheControl], "GET $path")
                val head = client.head(path)
                assertEquals(HttpStatusCode.ServiceUnavailable, head.status, "HEAD $path")
                assertEquals(null, head.headers[HttpHeaders.CacheControl], "HEAD $path")
            }
        }
    }

    @Test
    fun `an app route for a revalidated path still wins`() {
        val dir = BundleDir().withShell()
        dir.write("telemetry-config.js", "bundle-copy")
        dir.write("build-info.js", "bundle-info")
        try {
            testApplication {
                routing {
                    get("/telemetry-config.js") { call.respondText("app-route") }
                    head("/telemetry-config.js") { call.respondText("app-route") }
                    spaBundle(bundleFor(DirectorySource(dir.root)))
                }
                val get = client.get("/telemetry-config.js")
                assertEquals(HttpStatusCode.OK, get.status)
                assertEquals("app-route", get.bodyAsText())
                assertEquals(null, get.headers[HttpHeaders.CacheControl])

                val head = client.head("/telemetry-config.js")
                assertEquals(HttpStatusCode.OK, head.status)
                assertEquals(null, head.headers[HttpHeaders.CacheControl])

                assertEquals("bundle-info", client.get("/build-info.js").bodyAsText())
                assertEquals("no-cache", client.get("/build-info.js").headers[HttpHeaders.CacheControl])
            }
        } finally {
            dir.delete()
        }
    }

    @Test
    fun `other methods never get the shell`() {
        val dir = BundleDir().withShell()
        dir.write("app.js", "x")
        withBundle(dir) {
            for (method in listOf(HttpMethod.Post, HttpMethod.Put, HttpMethod.Delete, HttpMethod.Patch)) {
                for (path in listOf("/", "/library/game/42", "/app.js")) {
                    val response = client.request(path) { this.method = method }
                    // Ktor answers 405 for a path with a GET route and 404 for one only the tailcard matches.
                    assertTrue(
                        response.status in listOf(HttpStatusCode.NotFound, HttpStatusCode.MethodNotAllowed),
                        "$method $path answered ${response.status}",
                    )
                    assertFalse(response.bodyAsText().contains("shell-marker"), "$method $path")
                }
            }
        }
    }

    @Test
    fun `unknown api paths are a JSON 404 for every method`() {
        val dir = BundleDir().withShell()
        withBundle(dir) {
            for (path in listOf("/api", "/api/", "/api/nope", "/api/one/two/three", "/%61pi/nope")) {
                val get = client.get(path)
                assertEquals(HttpStatusCode.NotFound, get.status, path)
                assertEquals(ContentType.Application.Json, get.type(), path)
                assertEquals(API_NOT_FOUND, get.bodyAsText(), path)

                val post = client.post(path)
                assertEquals(HttpStatusCode.NotFound, post.status, path)
                assertEquals(API_NOT_FOUND, post.bodyAsText(), path)
            }
        }
    }

    @Test
    fun `the api boundary is the path segment, not a string prefix`() {
        val dir = BundleDir().withShell()
        withBundle(dir) {
            for (path in listOf("/apix", "/apiary", "/apix/thing", "/api.v2", "/API/nope", "/x/api/nope")) {
                val response = client.get(path)
                assertEquals(HttpStatusCode.OK, response.status, path)
                assertEquals(SHELL, response.bodyAsText(), path)
            }
        }
    }

    @Test
    fun `real api routes are not shadowed and files under api are not served`() {
        val dir = BundleDir().withShell()
        dir.write("api/leak.js", "leak")
        withBundle(dir) {
            assertEquals("""{"ok":true}""", client.get("/api/health").bodyAsText())
            val leak = client.get("/api/leak.js")
            assertEquals(HttpStatusCode.NotFound, leak.status)
            assertEquals(API_NOT_FOUND, leak.bodyAsText())
        }
    }

    // --- Hostile paths: nothing outside the bundle root is ever served. ---

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.assertNoLeak(path: String) {
        for (response in listOf(client.get(path), client.head(path))) {
            assertFalse(response.bodyAsText().contains(SECRET), "leaked through $path")
        }
        val get = client.get(path)
        assertTrue(
            get.status == HttpStatusCode.NotFound || get.bodyAsText() == SHELL,
            "$path answered ${get.status}",
        )
    }

    @Test
    fun `parent traversal does not escape the root`() {
        val dir = BundleDir().withShell()
        withBundle(dir) {
            val paths = listOf(
                "/../secret.txt",
                "/..%2fsecret.txt",
                "/%2e%2e/secret.txt",
                "/%2e%2e%2fsecret.txt",
                "/%2E%2E/secret.txt",
                "/a/../../secret.txt",
                "/a/%2e%2e/%2e%2e/secret.txt",
                "/..;/secret.txt",
                "/....//secret.txt",
                "/.%2e/secret.txt",
                "/%2e./secret.txt",
            )
            for (path in paths) assertNoLeak(path)
        }
    }

    @Test
    fun `double-encoded traversal is a plain name, not a parent`() {
        val dir = BundleDir().withShell()
        withBundle(dir) {
            val paths = listOf(
                "/%252e%252e/secret.txt",
                "/%252e%252e%252fsecret.txt",
                "/%25%32%65%25%32%65/secret.txt",
            )
            for (path in paths) assertNoLeak(path)
        }
    }

    @Test
    fun `absolute paths are taken relative to the root`() {
        val dir = BundleDir().withShell()
        withBundle(dir) {
            val absolute = dir.secret.toString().trimStart('/')
            for (path in listOf("/%2f$absolute", "/$absolute", "/..//$absolute", "/./$absolute")) {
                assertNoLeak(path)
            }
        }
    }

    @Test
    fun `backslashes and NUL bytes are never part of a served path`() {
        val dir = BundleDir().withShell()
        withBundle(dir) {
            val paths = listOf(
                "/..%5csecret.txt",
                "/%5c..%5csecret.txt",
                "/..\\secret.txt",
                "/secret.txt%00.js",
                "/%00",
                "/app%00.js",
            )
            for (path in paths) assertNoLeak(path)
            assertEquals(HttpStatusCode.NotFound, client.get("/..%5csecret.txt").status)
            assertEquals(HttpStatusCode.NotFound, client.get("/x%00.js").status)
        }
    }

    @Test
    fun `a symlink inside the root cannot point outside it`() {
        val dir = BundleDir().withShell()
        val outsideDir = dir.base.resolve("outside").also { it.createDirectories() }
        outsideDir.resolve("secret.js").writeText(SECRET)
        Files.createSymbolicLink(dir.root.resolve("linked-dir"), outsideDir)
        Files.createSymbolicLink(dir.root.resolve("linked-file.js"), dir.secret)
        withBundle(dir) {
            for (path in listOf("/linked-dir/secret.js", "/linked-file.js", "/linked-dir")) {
                val response = client.get(path)
                assertFalse(response.bodyAsText().contains(SECRET), path)
            }
            assertEquals(HttpStatusCode.NotFound, client.get("/linked-dir/secret.js").status)
            assertEquals(HttpStatusCode.NotFound, client.get("/linked-file.js").status)
        }
    }

    @Test
    fun `a symlink that stays inside the root is served`() {
        val dir = BundleDir().withShell()
        dir.write("real/app.js", "real-bundle")
        Files.createSymbolicLink(dir.root.resolve("alias.js"), dir.root.resolve("real/app.js"))
        withBundle(dir) {
            assertEquals("real-bundle", client.get("/alias.js").bodyAsText())
        }
    }

    @Test
    fun `a directory is never listed or served as a file`() {
        val dir = BundleDir().withShell()
        dir.write("docs/guide.js", "guide")
        dir.write("folder.js/inner.txt", "inner")
        withBundle(dir) {
            for (path in listOf("/docs", "/docs/")) {
                val response = client.get(path)
                assertEquals(SHELL, response.bodyAsText(), path)
                assertFalse(response.bodyAsText().contains("guide.js"), path)
            }
            assertEquals(HttpStatusCode.NotFound, client.get("/folder.js").status)
        }
    }

    // --- The classpath source. ---

    private fun classpathOver(dir: BundleDir): StaticSource {
        val loader = java.net.URLClassLoader(arrayOf(dir.base.toUri().toURL()), null)
        return ClasspathSource(loader, "root")
    }

    @Test
    fun `the classpath source serves assets and the shell`() {
        val dir = BundleDir().withShell()
        dir.write("app.js", "from-classpath")
        withBundle(dir, source = classpathOver(dir)) {
            assertEquals("from-classpath", client.get("/app.js").bodyAsText())
            assertEquals(SHELL, client.get("/library/game/42").bodyAsText())
            assertEquals(HttpStatusCode.NotFound, client.get("/missing.js").status)
            assertEquals(HttpStatusCode.NotFound, client.get("/folder.js").status)
        }
    }

    @Test
    fun `the classpath source never lists a directory or leaves its prefix`() {
        val dir = BundleDir().withShell()
        dir.write("docs/guide.js", "guide")
        withBundle(dir, source = classpathOver(dir)) {
            val listing = client.get("/docs")
            assertEquals(SHELL, listing.bodyAsText())
            assertNoLeak("/../secret.txt")
            assertNoLeak("/%2e%2e/secret.txt")
        }
    }

    @Test
    fun `the classpath source without a bundle is 503`() {
        val dir = BundleDir()
        withBundle(dir, source = classpathOver(dir)) {
            assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/").status)
        }
    }
}
