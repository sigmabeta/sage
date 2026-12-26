# `:common:images-coil`

> The Coil-aware image module: a seeded placeholder-bitmap generator, a `generated://` Coil
> fetcher, a Coil `Logger` that feeds Hatchet and analytics, and the browser apps' image loader.

Coil and Compose graphics live here and nowhere else in the image stack, so an app that only wants
`SourceInfo` and `PdfSize` (`:common:images`) does not inherit them. (`:common:ui:composables` also
uses Coil, for its own image loading.)

## Contents

| File | What it is |
| --- | --- |
| `BitmapGenerator.kt` | `BitmapGenerator.generateBitmap(sourceInfo, width?, height?)`: draws a deterministic per-row gradient into an `ImageBitmap`, seeded from `sourceInfo.hashCode()`. |
| `GeneratedBitmap.kt` | `@Composable GeneratedBitmap(sourceInfo, width?, height?)`: the generator drawn as an image, for previews. |
| `GeneratedImageFetcher.kt` | Coil `Fetcher` for `generated://<seed>?width=&height=` URLs, `GeneratedImageFetcher.urlFor(...)` to build them, and `generatedImageLoader(context)`. |
| `CoilImage.*.kt` | The one platform seam: `ImageBitmap` to a Coil `Image` (Android and JVM; JS fails loudly, see below). |
| `HatchetCoilLogger.kt` | Coil `Logger` that forwards to `Hatchet` and reports failures to `Analytics`. |
| `WebImageLoader.kt` | `buildWebImageLoader(...)`, JS only: the `ImageLoader` for a browser app whose server sends relative image paths. |
| `ServerPathMapper.kt` | Internal: turns those paths into full addresses, with a size the server can resize to. |

## The generator

Output is a **contract**: consumers record screenshot goldens from it, so the same seed and size
must keep producing the same pixels. Tests pin recorded pixel values; a deliberate change is a
golden re-record.

- No size: a seeded square of 16-31 px. One dimension: a square of that size. Both: that size.
- Width and height must be positive; zero or negative throws `IllegalArgumentException`. There is
  no upper bound, so a caller that takes sizes from outside (a URL) bounds them itself.
- Colours depend only on the seed. Pixels still vary with size, because the gradient runs across
  the width.

```kotlin
val art = BitmapGenerator.generateBitmap("album/42", width = 64, height = 64)
GeneratedBitmap(sourceInfo = "album/42", width = 64, modifier = Modifier.size(64.dp))
```

### Relation to `FakeImage`

`:common:ui:composables` has its own `FakeImage`, which draws a three-stop `Brush.linearGradient`
seeded by `SourceInfo`. It is a different design (a brush, no bitmap, different colours), and is
what SAGE's renderers show in inspection mode by default. It is deliberately not replaced by this
generator: that would change every recorded preview. This generator is what an app plugs in through
the renderers' preview-image hook when it wants bitmap artwork.

## The fetcher

```kotlin
val loader = generatedImageLoader(context)               // or add GeneratedImageFetcher.Factory()
val url = GeneratedImageFetcher.urlFor("album/42", width = 64)
```

The seed is the URL without query or fragment, so `?width=` / `?height=` change the size, never the
artwork. Coil's memory-cache key for a URL includes its query, so each size is cached separately and
a repeated request is a memory-cache hit. Non-positive or malformed size parameters are ignored.
On JS the browser draws `GeneratedBitmap` directly and never reaches the fetcher; a fetch there
throws.

## The logger

```kotlin
val logger = HatchetCoilLogger(hatchet, analytics, minLevel = Logger.Level.Warn)
```

`minLevel` is a parameter: `Warn` keeps Coil's per-request chatter out of the log, `Verbose` shows
all of it. A call with a throwable, or a message naming an `Exception`, is logged at `Severity.ERROR`
and reported to `Analytics.logError("ImageLoading", ...)` at any level. Other calls map Coil's
level to the matching `Severity`.

## The browser loader

Coil has no fetcher for `http(s)` addresses in the browser until one is registered, so a browser app
installs this loader before anything is composed:

```kotlin
SingletonImageLoader.setSafe { context ->
    buildWebImageLoader(
        context = context,
        baseUrl = apiBaseUrl,
        logger = HatchetCoilLogger(hatchet, analytics, minLevel = Logger.Level.Warn),
        httpClient = { httpClient },
        sizeBuckets = GridImageSize.entries.map { it.pixels },   // leave out if the server can't resize
    )
}
```

- `http://`, `https://` and `data:` addresses are requested as they are. Anything else is a path on the
  server and gets `baseUrl` in front, with exactly one `/` between them.
- With `sizeBuckets`, a server path also gets `size=<pixels>`: the smallest bucket at least as big as the
  request's larger dimension, or the largest bucket. The order of the list doesn't matter. A request
  with no pixel size (Coil's `ORIGINAL`) gets no `size`.
- Coil reports every failed load to the logger, a missing picture included. Pass an analytics that drops
  them if they are not app errors.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp`
- **Source sets:** `commonMain`, `androidMain`, `jvmMain`, `jsMain`; `jvmSharedTest`, `jvmTest`
- **Targets:** Android, JVM, JS (with `-Psage.js`)
- **SAGE dependencies:** `:common:logging`, `:common:analytics` (both `api`)
- **Other dependencies:** Coil core (`api`), Compose Multiplatform; for JS only, Ktor client core (`api`) and
  Coil's Ktor 3 network fetcher
- **Tests:** the generator, fetcher and loading tests are JVM only (`jvmTest`): they draw with Skia and
  need the desktop native library. The logger tests are in `jvmSharedTest`, over `:testing:test-support`, and so
  are the server path tests: base and path slashes, absolute and `data:` addresses, bucket choice, an
  existing query and a request with no pixel size. Nothing runs under `jsTest`, because the Node test
  runner cannot load Skiko; `buildWebImageLoader` itself is only compiled.
