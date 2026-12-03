# `:common:ui:page-strip`

> A page-strip viewer: every Page of a document in one horizontal strip that pans and zooms as one
> surface, plus the pure rules for where a Turn lands and which Page is the Focused page.

A page-strip viewer shows a Sheet as one horizontal strip of Pages, each sized to fit whole in the
viewport. The policy lives in pure functions, so the rules are tested without a UI; the `PageStrip`
composable only animates to their results. It draws its own tiles from a `DocumentRegionDecoder`
inside telephoto's `zoomable`, the same on Android and desktop.

## Contents

| File | What it is |
| --- | --- |
| `PageStripLayout.kt` | `data class PageStripLayout(pageCount, pageAspect, viewportWidth, viewportHeight, zoom = 1f)`: the strip's geometry (`pageWidth`, `stripWidth`, `isWide`, `fullyVisibleCount`) and queries on it (`pageStart`, `isFullyVisible`, `pageUnderViewportCentre`, `clampOffset`). |
| `PageStripPolicy.kt` | `TurnDirection`, `StripPosition(offset, focusedPage)`, and the policy functions `turn`, `canTurn`, `placePage` and `focusAfterScroll`. |
| `PageStrip.kt` | The `PageStrip` composable. |
| `PageStripState.kt` | `PageStripState` and `rememberPageStripState`. |
| `RememberDocumentRegionDecoder.kt` | `rememberDocumentRegionDecoder(source, config)`: opens and closes the document for a strip, as a `DecoderState`. |
| `DecoderState.kt` | `DecoderState` (`Loading`, `Ready(decoder)`, `Failed(cause, retry)`) and `decoderOrNull`. |
| `StripTiling.kt` | Internal tiling maths: `sampleSizeFor`, `visibleRegion`, `tilesCovering`, `baseTiles`. |
| `TileCache.kt` | Internal: decodes, caches, cancels and drops tiles. |

## Using it

```kotlin
val decoder = rememberDocumentRegionDecoder(source, config.copy(pageNumber = null))
if (decoder is DecoderState.Failed) return ErrorMessage(decoder.cause, onClick = decoder.retry)
val state = rememberPageStripState(initialPage = 0, onFocusedPageChange = { page -> … })
PageStrip(state, decoder.decoderOrNull, onTap = { toggleControls() }, pageDescription = { "page ${it + 1}" })

// Turn controls drawn by the caller:
Button(enabled = state.canTurnForward, onClick = { scope.launch { state.turn(TurnDirection.FORWARD) } })
```

`source` is a `DocumentRegionDecoderSource` from `:common:pdf`: in an app, the platform
`DocumentRegionDecoderFactory` (`PdfRendererDocumentRegionDecoderFactory` on Android,
`PdfBoxDocumentRegionDecoderFactory` on desktop); in a test, any lambda that opens a fake. `rememberDocumentRegionDecoder` returns a `DecoderState`: `Loading`, `Ready(decoder)` or
`Failed(cause, retry)`; a failure to open is reported, never thrown. A null decoder means loading, and the strip
draws nothing. Any `DocumentRegionDecoder` works,
for example a flat-colour fake in tests.

### Public API

```kotlin
@Composable fun PageStrip(state: PageStripState, decoder: DocumentRegionDecoder?, onTap: () -> Unit,
    modifier: Modifier = Modifier, pageDescription: (Int) -> String = { "page ${it + 1}" })

@Stable class PageStripState {
    val focusedPage: Int; val isZoomed: Boolean
    val canTurnForward: Boolean; val canTurnBackward: Boolean
    suspend fun turn(direction: TurnDirection)   // while zoomed, only resets the zoom
    suspend fun resetZoom()
}
@Composable fun rememberPageStripState(initialPage: Int, onFocusedPageChange: (Int) -> Unit,
    maxZoom: Float = DEFAULT_MAX_ZOOM): PageStripState
@Composable fun rememberDocumentRegionDecoder(source: DocumentRegionDecoderSource,
    config: PdfConfigById): DecoderState
sealed interface DecoderState { Loading; Ready(decoder); Failed(cause, retry) }
val DecoderState.decoderOrNull: DocumentRegionDecoder?
```

### Behaviour

- Swipes scroll freely. Pinch on a touch screen, or the mouse wheel with ctrl, cmd or alt held, zooms the whole strip, up to `maxZoom`. (Compose Desktop delivers no trackpad pinch gestures.)
- Left/Right and PageUp/PageDown Turn on key-down. A Turn animates for 250 ms and lands where `turn`
  says; its target is focused as it starts, and a Turn during another counts from where that one lands.
  A Turn while zoomed (`isZoomed`: more than 1% past the fitted size) only resets the zoom, then places
  the Focused page (the one under the centre) with `placePage`.
- The Focused page follows `focusAfterScroll` on every pan or zoom, `placePage(initialPage)` on opening
  and `placePage(focusedPage)` after a resize; each change calls `onFocusedPageChange`.
- The strip asks for keyboard focus when first shown. Taps call `onTap` and a double tap zooms; the strip
  draws no controls. A control drawn over the strip must consume the release of each tap it handles,
  or the strip counts it too, and two quick taps on a button zoom the strip.
- Each Page is a transparent semantics node with `pageDescription(page)` as its content description,
  inside the zoomed content, so its bounds follow pan and zoom. The default description is English;
  an app passes its own localised text.
- The strip is announced as a horizontal scroller: a `horizontalScrollAxisRange` (the zoomed offset and its
  maximum) and a `scrollBy` action that pans like a drag. Accessibility services and UI automation (for
  example UiAutomator's `By.scrollable(true)`) find it by these.

## Coordinates

- `pageAspect` is a Page's `width / height`. At zoom 1 a Page is `min(viewportWidth, viewportHeight *
  pageAspect)` wide, and Pages sit edge to edge with no gaps.
- Every length and offset is in **zoomed** strip coordinates: Page widths are multiplied by `zoom`,
  and an offset is the zoomed strip x at the viewport's left edge.
- Offsets are clamped to `[0, stripWidth - viewportWidth]`. A strip no wider than the viewport is
  centred, which shows up as the negative offset `-(viewportWidth - stripWidth) / 2`.
- Pages are 0-based.
- The composable hands telephoto the strip at its fitted size, top-left aligned and unscaled, so
  telephoto's `contentTransformation` maps directly: `zoom = scale.scaleX`, `offset = -offset.x`.

```kotlin
val layout = PageStripLayout(pageCount, pageAspect, viewportWidth, viewportHeight)
var position = placePage(layout, requestedPage)                       // opening
position = turn(layout, position.offset, position.focusedPage, TurnDirection.FORWARD)
val focus = focusAfterScroll(layout, previousOffset, newOffset, position.focusedPage)
position = placePage(resizedLayout, position.focusedPage)             // resize or rotation
```

## Tiling

- The decoder's virtual image is the whole strip. `virtualPxPerScreenPx = imageSize.height /
  (fittedStripHeight * zoom)`, and the sample size is the largest power of two at most that, at least 1.
- A base layer of one tile per Page, at the sample size that brings a Page within 512 px, is decoded
  once and always drawn, so a pan never shows blank.
- When the zoom needs a finer sample size than the base layer's, the visible region (from the
  transformation, plus a quarter-tile margin) is covered by a fixed grid of 512-px tiles
  (`512 * sampleSize` virtual px each), drawn over the base layer.
- Tiles are cached by (region, sample size). Tiles that leave the screen or go stale on a zoom change
  are dropped and their decodes cancelled. The decoder decodes off the main thread.

## Module facts

- **Plugins:** `sage.kmp`, `sage.compose.kmp`, `sage.compose.uitest`
- **Targets:** Android + JVM
- **Source sets:** `commonMain`; pure tests in `commonTest`, Compose UI tests in `jvmTest` (mirrored
  to `androidDeviceTest`)
- **Dependencies:** `:common:pdf` (api; the decoder types), `me.saket.telephoto:zoomable` (pan and
  zoom). Telephoto is a dependency of this module only.

## Tests

- `commonTest` pins narrow and wide Turns with odd and even counts of fully visible Pages, clamping at
  both ends, short strips and one-Page Sheets, `canTurn` at the ends, focus after a scroll and while
  zoomed, the opening and post-resize positions, and the tiling maths (sample size, visible region,
  tile grid coverage and edges, base layer).
- `jvmTest` drives `PageStrip` over a flat-colour fake decoder in a desktop Compose UI test: opening
  on a Page, key Turns and their 250 ms animation, two quick Turns, `canTurn` at the ends and before
  loading, a zoomed key press (it resets the zoom and keeps the Focused page whole), a resize, finer tiles
  when zoomed, focus after a swipe, taps, and the scroll semantics. `TileCacheTest` covers a tile wanted
  again while its old decode winds down. It also covers
  `rememberDocumentRegionDecoder` opening, closing and reporting a failure to open.
