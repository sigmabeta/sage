# `:common:pdf`

> Coil image loading for PDF pages: the request descriptor, the fetcher, the cache keyer, and the
> per-page decoders for Android and desktop.

An app describes one page of a PDF with a `PdfConfigById`, supplies a `PdfFileSource` that maps it to
a local file, and registers the fetcher, keyer and decoder with its Coil `ImageLoader`. Downloading,
disk caching and choosing between variants of a document stay in the app.

## Contents

| Type | Source set | What it is |
| --- | --- | --- |
| `PdfConfigById` | common | Addresses a page: `documentId`, `pageNumber?`, `isAltSelected`, `pdfSize`, `maxWidth?`, `maxHeight?`, `cacheVersion`. |
| `PdfFileSource` / `PdfFile` | common | `fun interface` `suspend getPdf(config): PdfFile(path: okio.Path, fromNetwork: Boolean)`. `fromNetwork` becomes Coil's `DataSource`. |
| `PdfImageFetcher` (+ `Factory`) | android + jvm | Coil `Fetcher<PdfConfigById>`. Needs a width, height and page number. Takes the `okio.FileSystem` the source's paths live on. |
| `PdfMetadata` | android + jvm | Page and size the fetcher hands to a decoder. |
| `PdfImageKeyer` / `PdfCacheKeyHook` | android + jvm / common | Coil `Keyer`. Key is `pdf-<documentId>-<hook>-alt=…-<page>-<w>-<h>-v=<cacheVersion>`. |
| `computePageBitmapSize` | common | Fits a page inside max bounds at a zoom. |
| `PdfImageDecoder`, `PdfToBitmapRenderer`, `BitmapRenderer` | android | One page through `android.graphics.pdf.PdfRenderer`. A page of ink on nothing comes back as `ALPHA_8` coverage; one that brings its own paper keeps its colours, as `ARGB_8888`. |
| `hasOwnPaper`, `isLightAndOpaque` | common | Whether a rendered page brings its own paper, as a scan does: at least a quarter of it is opaque and light. |
| `PdfRenderTrace` | android | Optional hook around each render: one whole-page render, or the page renders of one `decodeRegion` call. It excludes the bitmap allocation, the dispatcher hop and the wait for the lock. Defaults to none. |
| `PdfRenderFailureHandler` | common | `fun interface` `onRenderFailed(file: okio.Path, cause)`, called by the Android page renderer before it rethrows. SAGE never deletes or changes the file; the app decides (delete it so the next request re-downloads, report it). Defaults to `None`. |
| `PdfBoxImageDecoder` | jvm | One page through PDFBox, as a skia bitmap. |
| `DocumentRegionDecoder` | common | Every Page side by side as one virtual image: `pageCount`, `pageAspectRatio`, `imageSize`, `decodeRegion(region, sampleSize)`. Outside the document is transparent. |
| `DocumentRegionDecoderSource` | common | `fun interface` `suspend open(config): DocumentRegionDecoder`, for a whole document. A fake opens from the config alone. |
| `DocumentRegionDecoderFactory` | common | The `DocumentRegionDecoderSource` over a PDF file: `open(config)` for a whole document (`pageNumber` must be null). `scale` is pixels per PDF point, default 4. |
| `PdfRendererDocumentRegionDecoderFactory` | android | The decoder over `PdfRenderer`: `scale` and `trace`, the latter defaulting to none. Not testable on the host; covered by a device gate. |
| `PdfBoxDocumentRegionDecoderFactory` | jvm | The decoder over PDFBox, tested on the host. |

## Using it

```kotlin
val loader = ImageLoader.Builder(context)
    .components {
        add(PdfImageKeyer(hook = { config -> selectedPart.apiId }))   // what else makes an entry unique
        add(PdfImageFetcher.Factory(fileSource = { config -> download(config) }, FileSystem.SYSTEM))
        add(PdfImageDecoder.Factory(hatchet, failureHandler = { file, _ -> … }))  // android; PdfBoxImageDecoder.Factory on desktop
    }
    .build()

AsyncImage(PdfConfigById(documentId = song.id, pageNumber = 0, isAltSelected = false,
    pdfSize = PdfSize.FILL, maxWidth = 1080, maxHeight = 1920), …)
```

`PdfCacheKeyHook` exists because the config does not say everything that changes the pixels: an app
that renders a different file per instrument part adds the part, so parts of one document get separate
cache entries. The default hook adds nothing.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`, and `sage.compose.kmp`. There are no
  composables, but `DocumentRegionDecoder` speaks Compose UI types (`ImageBitmap`, `IntRect`, `IntSize`).
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`. The JS target gets the common code only.
- **SAGE/module dependencies:** `:common:images` (`PdfSize`), `:common:logging`
- **Libraries:** okio and coroutines (common), Coil core (android + jvm), PDFBox (jvm), core-ktx (android)
