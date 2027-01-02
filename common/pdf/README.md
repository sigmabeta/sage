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
| `DocumentRegionDecoder` | common | Every Page of the document (or of its range) side by side as one virtual image: `pageCount`, `pageAspectRatio`, `imageSize`, `decodeRegion(region, sampleSize)`, and `original`, the decoder under any wrappers. Outside the document is transparent. |
| `PageMargins` | common | `left`, `top`, `right` and `bottom`: what to leave out on each side of all of a document's Pages, in fractions of the Page. Four numbers an app can store. |
| `findMargins` | common | `suspend fun DocumentRegionDecoder.findMargins(eachPage)`: the blank margins that all Pages share. See [Margins](#margins). |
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

## Margins

`decoder.findMargins()` looks for the blank margins that every Page of the document has, or every Page of its range,
so that a viewer can leave them out. The strips of `:common:ui:page-strip` do both: an app calls it only to find
margins ahead of time.

- **One answer for all Pages.** Each side is the least that any Page allows, and the sides can differ. Blank Pages,
  and ones that can't be read, don't count. At least half of the width and of the height is kept.
- **Where the music ends.** On a Page with its own paper, ink is what is darker than the paper around it, so grey,
  yellow and unevenly lit scans work as typeset Pages do. About 11 points of space are left around it. Sizes here are
  for a Page the size of US Letter, and scale with the Page.
- **What is left out:** specks up to 3 points that are more than 24 points from anything else; a solid dark band or
  wedge along a side, as scanners leave, up to 60 points deep and at least 63 long; and two or more punch holes,
  round, alike, in line near a side, and with nothing on them.
- **What is kept, when in doubt:** anything else, a page number or a lone note included. A dark edge stays if anything
  is printed on it or if it is only mid-grey, and then it limits that side. What sticks out of an edge, as a digit
  that touches it or staff lines that run into it, stays. So does a number in a filled circle.
- **Faint lines.** A line too faint for its single pixels to be told from noise counts when it is at least 20 points
  long and stands out from the paper around it, as a pencilled hairpin in a pale scan does.
- **Cost.** Each Page is rendered once, at about a pixel per point, one at a time, and dropped. On a fast desktop a
  typeset chart of 2 Pages took 130 ms the first time and 11 to 14 ms after that, and a 500-Page book of 300 dpi scans
  46 s, 93 ms a Page, nearly all of it PDFBox decoding the scans. The look for faint lines, added since, takes about 5
  ms more a Page. It stops early once a Page leaves nothing to trim. PDFBox keeps decoded scans until memory is short,
  whoever renders them.
- A render of a Page holds the document's lock, so a tile asked for meanwhile waits for one Page at most. Pass
  `eachPage` to wait before each, as the strips do.
- It looks at `DocumentRegionDecoder.original`, past a wrapper that recolours. A wrapper made with `by inner` has that
  right; one that moves things on the Page must return itself.

Known limits:

- One Page with ink near an edge, such as a cover that is a picture, keeps that edge for the whole document. Open a
  tune of a book with its `pageRange`.
- A dark line that doesn't touch the side, a hole that is only an outline, a hole by itself, a stain, and a scan
  darker than a light grey limit the trim.
- Faint marks that aren't long lines are only seen where a pixel, which is a point of the Page, is an eighth darker
  than its paper. A pencilled digit in hairline strokes may not be, nor a long line that darkens its paper by less
  than about a twelfth over two points, or by less than a noisy scan's noise. They are cut if they are further out
  than all else in the document.
- Print that is within an eighth of the full range from black to paper of the dark band or disc it is on isn't seen
  either.
- Print that is no more than a fifth darker than its paper, and wholly within 4 points of a dark scan edge, goes with
  it.
- A mark up to 3 points that is alone in the margin, such as a dot or a full stop, is taken for dirt.
- A Page that couldn't be read when it was looked at, but can be later, may be cut.

## Tests

`jvmTest` covers the desktop decoders over generated PDFs; `PdfPageRangeTest` also checks which Pages' content PDFBox
read. `PdfPageRangeDeviceTest` (`androidDeviceTest`) runs a range through a real `PdfRenderer`, and
`FindMarginsDeviceTest` the search for margins. `MarginsOfPageTest` looks for the margins of made-up Pages: typeset,
scans on grey and yellow paper, specks, dark edges, holes, skew and a page number alone. Run the device tests with
`./gradlew :common:pdf:connectedAndroidDeviceTest` on a connected device; the gate does not.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`, and `sage.compose.kmp`. There are no
  composables, but `DocumentRegionDecoder` speaks Compose UI types (`ImageBitmap`, `IntRect`, `IntSize`).
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`. The JS target gets the common code only.
- **SAGE/module dependencies:** `:common:images` (`PdfSize`), `:common:logging`
- **Libraries:** okio and coroutines (common), Coil core (android + jvm), PDFBox (jvm), core-ktx (android)
