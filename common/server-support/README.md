# `:common:server-support`

> Ktor helpers for a web app's server: read the environment, decide whether a bind address is
> loopback, serve a single-page bundle, and answer unknown API paths with a JSON 404.

A plain-JVM module and the only one that depends on Ktor's server (`ktor-server-core`, exposed as
`api`). It brings no engine; the app picks Netty or CIO. Names, defaults, error documents and the
bundle's location are all the app's.

## Environment

```kotlin
val env = EnvReader.system()           // EnvReader.of(map) in tests
val port = env.port("MY_APP_PORT", default = 8080)
val host = env.text("MY_APP_BIND_HOST", default = "0.0.0.0")
val secure = env.flag("MY_APP_SECURE_COOKIE")
val origins = env.list("MY_APP_CORS_ORIGINS")
```

| Read | Unset or unusable gives | Notes |
| --- | --- | --- |
| `port(name, default)` | `default` | A value with whitespace or a non-number is unusable. Not range-checked: `70000` is returned and fails at bind time |
| `text(name)` / `text(name, default)` | `null` / `default` | Blank counts as unset. The value is returned raw, not trimmed |
| `flag(name)` | `false` | `true`, `1`, `yes`, `on`, any case, trimmed; anything else is false |
| `list(name)` | empty | Comma-separated, trimmed, blanks dropped |

A required variable is the app's to enforce: `text(name) ?: fail(...)`.

## Loopback

`isLoopbackHost(host)` decides from the text alone and never makes a DNS lookup. True for
`localhost`, a dotted-quad IPv4 address in `127.0.0.0/8`, `::1` and `0:0:0:0:0:0:0:1` (the IPv6
ones optionally in a matching pair of brackets), ignoring case and surrounding whitespace.

Everything else is false, deliberately: it decides whether a "this server is exposed" warning is
silenced. That includes `0.0.0.0`, `::`, host names that only look like an address
(`127.0.0.1.example.com`), short and hex forms (`127.1`, `0x7f.1`, `2130706433`), IPv4-mapped IPv6
(`::ffff:127.0.0.1`) and IPv6 with a zone id (`::1%lo0`).

## Serving a bundle

```kotlin
routing {
    // the app's own /api routes first or alongside; the more specific route wins
    apiNotFound(notFoundBody = """{"error":"Not found"}""")
    spaBundle(
        SpaBundle(
            source = ClasspathSource(classLoader, prefix = "static"), // or DirectorySource(path)
            assets = AssetRules.extensions("js", "mjs", "wasm", "css", "png", "json", "map"),
            missingBundle = MissingBundleResponse(
                status = HttpStatusCode.ServiceUnavailable,
                contentType = ContentType.Text.Plain,
                body = "The web bundle is not installed in this server.",
            ),
            // Optional; the default. Names files whose names never change but whose content
            // changes with a deployment. The shell (indexName) is always in the default set.
            revalidateAssets = setOf("telemetry-config.js", "build-info.js", "index.html"),
        ),
    )
}
```

For GET and HEAD, a request is answered in this order:

1. A path with a `..` segment, a backslash, a slash inside a segment or a NUL byte: 404, whatever it
   names. Ktor has decoded the path once, so `%2e%2e` is `..` and `%252e%252e` is a plain name.
2. A file in the bundle: its bytes, typed from its name. HEAD gets the status and headers only. A
   file named in `revalidateAssets` also gets `Cache-Control: no-cache`.
3. A path the asset rule calls an asset, with no such file: 404 `Not found` (plain text). HTML for a
   missing script URL fails far from its cause.
4. Anything else, directories included: the shell (`index.html`, `text/html`); when the bundle has
   no shell, `missingBundle`: its status, content type and body are all the app's. The shell also
   gets `Cache-Control: no-cache` when `indexName` is in `revalidateAssets`, which the default set
   includes.

Other methods are not handled; Ktor answers 404 or 405. 404s and `missingBundle` carry no
`Cache-Control` header.

**Revalidated assets.** `revalidateAssets` defaults to `DEFAULT_REVALIDATE_ASSETS` plus `indexName`:
`telemetry-config.js` and `build-info.js` from `sage.js.app`, plus the shell (also when it is served
for an app route). Their names are fixed, but their content changes with a deployment, so a browser
must check them again on each load. Because the server sends no `ETag` or `Last-Modified`, `no-cache`
means a full download each time; the files are small. The app bundle (`app.js`, named by
`sageJsApp.outputFileName`) has a stable name too, but it is large: re-downloading the whole bundle
on every load with no validators is not worth it, so it is not in the default set. Prefer hashed
bundle names or a reverse proxy's cache policy if it must be invalidated too. An app route for one
of these paths, registered on the same route block, still wins by Ktor's route quality.

**Asset rules.** `AssetRules.extensions(...)` matches the last segment's extension, without case, so
a content id with a dot (`/item/v1.2.3`) is an app route. `AssetRules.directories(...)` matches the
first segment, and `AssetRules.any(...)` combines rules; `AssetRule` is a one-method interface for
anything else. There is deliberately no "any dot is an asset" rule.

**Sources.** `DirectorySource(root)` serves a file only when its real path, with links resolved, is
still under the real root, so a symlink cannot lead out. `ClasspathSource(loader, prefix)` serves
resources below a prefix; a resource that is a directory is not a file.

## API 404

`apiNotFound(body, prefix = "/api")` answers `/api` and everything below it, for every method, with
404 and `body` as `application/json`. The boundary is the path segment, case-sensitive: `/apix` and
`/API/x` are app routes. Real routes under the prefix still win by Ktor's route quality.

## Checks

`./gradlew :common:server-support:check`. The tests run Ktor's `testApplication` over a temp
directory and a class loader on it, including traversal, symlink, directory and hostile-host cases.

## Module facts

- **Plugin:** `sage.jvm`; opted out of its Android API check (`sageJvm { androidApiCheck = false }`), since no
  Android code depends on a Ktor server
- **Targets:** JVM only (Ktor's server)
- **Source sets:** `main`, `test`
- **Dependencies:** `ktor-server-core` (`api`: routes and content types are in public signatures); tests use
  `ktor-server-test-host` and JUnit 4
