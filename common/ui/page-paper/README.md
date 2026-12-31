# `:common:ui:page-paper`

> The Pages of a document on light, dark or gentle paper, whether they are typeset or scanned.

SAGE's PDF decoders draw a Page as the file has it: a typeset Page is ink on transparency, and a scan is
one opaque image, usually off-white and unevenly lit. This module lays either on the paper a reader
chose. It wraps the decoder a page strip draws from, so the strip needs no changes.

## Contents

| Type | Source set | What it is |
| --- | --- | --- |
| `PagePaper` | common | `LIGHT` (black on white), `DARK` (white on black), `GENTLE` (black on beige). Store it by `name`. |
| `LocalPagePaper` | common | The paper in use, `LIGHT` unless provided. |
| `PagePaper.paperColor`, `.contentColor`, `.contentColorFilter` | common | The colours, and a filter that turns black ink into `contentColor` and white into `paperColor` (null when there is nothing to change). For placeholders, previews and backgrounds. |
| `PagePaperDecoder(inner, paper, dispatcher)` | common | A `DocumentRegionDecoder` whose tiles are laid on `paper`. Closing it closes `inner`. |
| `PagePaperSource(inner, paper, dispatcher)` | common | The same for a `DocumentRegionDecoderSource`. A document with no Pages fails to open. |
| `ImageBitmap.onPaper(paper, dispatcher)` | common | One whole-Page image, such as a thumbnail, laid on `paper`. |
| `PagePaperTransformation(paper)` | android + jvm | `onPaper` as a Coil transformation, cached per paper. |

## Using it

```kotlin
val paper = LocalPagePaper.current

// A strip that opens its own documents, and one over a document the caller opened:
DocumentStrip(state, documents, source = remember(source, paper) { PagePaperSource(source, paper) }, …)
PageStrip(state, decoder = remember(decoder, paper) { decoder?.let { PagePaperDecoder(it, paper) } }, …)

// A thumbnail:
ImageRequest.Builder(context).data(pdfConfig).transformations(PagePaperTransformation(paper)).build()
```

The results are opaque: don't add a `contentColorFilter` on top.

## How a Page is recoloured

- **Typeset:** the ink goes through `contentColorFilter` and is drawn over `paperColor`.
- **Scanned:** a Page counts as a scan when at least a quarter of it is opaque and light
  (`hasOwnPaper` in `:common:pdf`) and that paper isn't already plain white. A Page drawn on a white background of its
  own isn't a scan, whatever pale panels it has: it has white in it and almost none of the pixel-to-pixel slopes
  and noise that a scan's shadows have. The brightness of a scan's paper is read into a grid of 36 rows (fewer in an
  image under 252 px high, so that a cell is never under 7 px), a colour channel at a time. Each pixel is divided by the paper around it, which
  removes shading and yellowing; the last 5% before white is taken for noise and becomes paper; and
  the ink is stretched to full black. The result is mapped onto the chosen paper. Typeset ink on such a
  Page, and any part the image leaves uncovered, come out on the same paper.
- **Tiles agree.** A Page is judged once, from a render of all of it within 512 px of height. That is a page
  strip's first layer, so judging costs no extra render there. The grid is read at a pixel's place on
  the Page, so there are no seams.
- **Cost.** For a 512 px tile of a scan, 1.5 to 2.5 ms on a desktop, where rendering the tile takes 5 to
  12 ms. It happens once per tile, on `dispatcher` (`Dispatchers.Default`), never while drawing.

Limits:

- A typeset Page with no background and pale panels over more than a quarter of it is taken for a scan, and its
  panels become paper. So are the panels of a Page drawn on white when less than a tenth of its light part is white,
  or when gradients or photographs cover more than about 1/64 of it.
- A scan over less than a quarter of a typeset Page keeps its shading, as does a perfectly flat, noiseless one
  on a white Page.
- Photographs and a scanner's black edges are ink, so they are reversed on dark paper. The pale parts of a photograph
  on a scanned Page are taken for paper and lose their detail.
- A scan whose own paper is darker than about 55% brightness isn't recognised, and is recoloured as ink.
- Thumbnails under about 200 px high lose some faint ink: once blurred that far, much of it is within the 5% taken
  for noise. In the smallest, the grid is too coarse to remove a narrow shadow fully.
- A thumbnail through `PagePaperTransformation` loads again when the paper changes, because its result is per paper.

## Module facts

- **Plugins:** `sage.kmp`, `sage.compose.kmp`
- **Targets:** Android, JVM
- **Coordinate:** `net.sigmabeta.sage:page-paper`
- **Dependencies:** `:common:pdf` (api; the decoder types), Coil core (api, android + jvm; the transformation)

## Tests

- `TypesetPageTest` compares typeset Pages, black, coloured and pale ink included, pixel for pixel with a
  frozen copy of the colour matrix, on every paper.
- `ScannedPageTest` renders made-up scans from PDFs (1-bit; grey with shading, a binding shadow, noise and
  faint lines; yellowed; an image and vector ink on one Page) and checks that blank patches are paper and
  staff lines stay visible, on every paper and at several sample sizes.
- `PagePaperDecoderTest` covers tiles agreeing, Pages side by side, the number of renders, closing and opening.
  `PagePaperTransformationTest` loads thumbnails through Coil.
- `ScannedPageDeviceTest` (instrumented, run with
  `./gradlew :common:ui:page-paper:connectedAndroidDeviceTest` on a connected device; the gate does not run
  it) does the same through Android's `PdfRenderer`, for a tile and a thumbnail, and logs the time per tile.
