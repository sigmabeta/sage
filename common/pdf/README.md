# `:common:pdf`

> Coil image loading for PDF pages: the request descriptor, the fetcher, the cache keyer, and the
> per-page decoders for Android and desktop.

An app describes one page of a PDF with a `PdfConfigById`, supplies a `PdfFileSource` that maps it to
a local file, and registers the fetcher, keyer and decoder with its Coil `ImageLoader`. Downloading,
disk caching and choosing between variants of a document stay in the app.

## Contents

| Type | Source set | What it is |
| --- | --- | --- |
| `PdfConfigById` | common | Addresses a page: `documentId`, `pageNumber?`, `isAltSelected`, `pdfSize`, `maxWidth?`, `maxHeight?`, `cacheVersion`, `pageRange?`. |
| `PdfPageRange` | common | `first` to `last` (inclusive, 0-based): the Pages of a file to open as if they were the whole document. See [Page ranges](#page-ranges). |
| `PdfFileSource` / `PdfFile` | common | `fun interface` `suspend getPdf(config): PdfFile(path: okio.Path, fromNetwork: Boolean)`. `fromNetwork` becomes Coil's `DataSource`. |
| `PdfImageFetcher` (+ `Factory`) | android + jvm | Coil `Fetcher<PdfConfigById>`. Needs a width, height and page number. Takes the `okio.FileSystem` the source's paths live on. |
| `PdfMetadata` | android + jvm | Page and size the fetcher hands to a decoder. |
| `PdfImageKeyer` / `PdfCacheKeyHook` | android + jvm / common | Coil `Keyer`. Key is `pdf-<documentId>-<hook>-alt=…-<page>-<w>-<h>-v=<cacheVersion>`, plus `-pages=<first>..<last>` only when the config has a range. |
| `computePageBitmapSize` | common | Fits a page inside max bounds at a zoom. |
| `PdfImageDecoder`, `PdfToBitmapRenderer`, `BitmapRenderer` | android | One page through `android.graphics.pdf.PdfRenderer`. A page of ink on nothing comes back as `ALPHA_8` coverage; one that brings its own paper keeps its colours, as `ARGB_8888`. |
| `hasOwnPaper`, `isLightAndOpaque` | common | Whether a rendered page brings its own paper, as a scan does: at least a quarter of it is opaque and light. |
| `PdfRenderTrace` | android | Optional hook around each render: one whole-page render, or the page renders of one `decodeRegion` call. It excludes the bitmap allocation, the dispatcher hop and the wait for the lock. Defaults to none. |
| `PdfRenderFailureHandler` | common | `fun interface` `onRenderFailed(file: okio.Path, cause)`, called by the Android page renderer before it rethrows. SAGE never deletes or changes the file; the app decides (delete it so the next request re-downloads, report it). Defaults to `None`. |
| `PdfBoxImageDecoder` | jvm | One page through PDFBox, as a skia bitmap. |
| `DocumentRegionDecoder` | common | Every Page of the document (or of its range) side by side as one virtual image: `pageCount`, `pageAspectRatio`, `imageSize`, `decodeRegion(region, sampleSize)`. Outside the document is transparent. |
| `DocumentRegionDecoderSource` | common | `fun interface` `suspend open(config): DocumentRegionDecoder`, for a document or a range of one. A fake opens from the config alone. |
| `DocumentRegionDecoderFactory` | common | The `DocumentRegionDecoderSource` over a PDF file: `open(config)` for a whole document, or its `pageRange` (`pageNumber` must be null). A subclass implements `openFile(path, scale, pageRange)`. `scale` is pixels per PDF point, default 4. |
| `PdfRendererDocumentRegionDecoderFactory` | android | The decoder over `PdfRenderer`: `scale` and `trace`, the latter defaulting to none. Not testable on the host; covered on a device by `PdfPageRangeDeviceTest`. |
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

## Page ranges

An app that shows part of a file, such as one tune in a 500-page book, opens it with a `pageRange`:

```kotlin
val tune = PdfConfigById(documentId = book.id, pageNumber = null, isAltSelected = false,
    pdfSize = PdfSize.FILL, pageRange = PdfPageRange(first = 300, last = 301))
factory.open(tune).pageCount   // 2
```

- The decoder's Page count, image and aspect ratio are the range's, and the aspect ratio comes from the
  range's own first Page. No other Page is laid out, decoded, or opened to measure.
- A range that isn't wholly in the file (negative, reversed or past the end) makes `open` throw
  `IllegalArgumentException`, leaving no file open. It is never clamped.
- Each `open` has its own copy of the document, so ranges of one file, overlapping ones included, can be
  open at once.
- The range is part of the config's equality, so anything keyed by the config keeps two ranges apart.
  `PdfFileSource.getPdf` gets the config with its range: key a download by `documentId`, not by the config,
  or each range downloads the file again.
- An image of one Page has no range. Its `pageNumber` counts from the file's first Page, and
  `PdfImageFetcher` rejects a config with a `pageRange`.
- PDFBox reads the whole file's index, but a Page's content only when it is drawn. Opening a range costs the
  same wherever it is in the file. In a 500-page file that was about 2 ms and 3 MB more than opening a file
  with only those two Pages, for a 4 MB file and a 94 MB one alike. An image of a late Page took as long as
  one of the first.

## Tests

`jvmTest` covers the desktop decoders over generated PDFs; `PdfPageRangeTest` also checks which Pages'
content PDFBox read. `PdfPageRangeDeviceTest` (`androidDeviceTest`) runs a range through a real
`PdfRenderer`. Run it with `./gradlew :common:pdf:connectedAndroidDeviceTest` on a connected device; the
gate does not.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`, and `sage.compose.kmp`. There are no
  composables, but `DocumentRegionDecoder` speaks Compose UI types (`ImageBitmap`, `IntRect`, `IntSize`).
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`. The JS target gets the common code only.
- **SAGE/module dependencies:** `:common:images` (`PdfSize`), `:common:logging`
- **Libraries:** okio and coroutines (common), Coil core (android + jvm), PDFBox (jvm), core-ktx (android)
