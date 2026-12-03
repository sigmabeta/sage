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
| `PdfImageFetcher` (+ `Factory`) | common | Coil `Fetcher<PdfConfigById>`. Needs a width, height and page number. Takes the `okio.FileSystem` the source's paths live on. |
| `PdfMetadata` | common | Page and size the fetcher hands to a decoder. |
| `PdfImageKeyer` / `PdfCacheKeyHook` | common | Coil `Keyer`. Key is `pdf-<documentId>-<hook>-alt=…-<page>-<w>-<h>-v=<cacheVersion>`. |
| `computePageBitmapSize` | common | Fits a page inside max bounds at a zoom. |
| `PdfImageDecoder`, `PdfToBitmapRenderer`, `BitmapRenderer` | android | One page through `android.graphics.pdf.PdfRenderer`. |
| `PdfRenderTrace` | android | Optional hook around each render. Defaults to none. |
| `PdfBoxImageDecoder` | jvm | One page through PDFBox, as a skia bitmap. |

## Using it

```kotlin
val loader = ImageLoader.Builder(context)
    .components {
        add(PdfImageKeyer(hook = { config -> selectedPart.apiId }))   // what else makes an entry unique
        add(PdfImageFetcher.Factory(fileSource = { config -> download(config) }, FileSystem.SYSTEM))
        add(PdfImageDecoder.Factory(hatchet))                         // android; PdfBoxImageDecoder.Factory on desktop
    }
    .build()

AsyncImage(PdfConfigById(documentId = song.id, pageNumber = 0, isAltSelected = false,
    pdfSize = PdfSize.FILL, maxWidth = 1080, maxHeight = 1920), …)
```

`PdfCacheKeyHook` exists because the config does not say everything that changes the pixels: an app
that renders a different file per instrument part adds the part, so parts of one document get separate
cache entries. The default hook adds nothing.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` (and `sage.compose.kmp` + the Compose plugin, only so the JVM
  tests get Skia's native library; there is no Compose code)
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`. The JS target gets the common code only.
- **SAGE/module dependencies:** `:common:images` (`PdfSize`), `:common:logging`
- **Libraries:** Coil core and okio (common), PDFBox (jvm), core-ktx (android)
