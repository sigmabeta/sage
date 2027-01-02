# `:common:ui:page-strip`

> A page-strip viewer: every Page of a document, or of several documents, in one horizontal strip
> that pans and zooms as one surface, plus the pure rules for where a Turn lands and which Page is the
> Focused page.

A page-strip viewer shows a Sheet as one horizontal strip of Pages, each sized to fit whole in the
viewport. The policy lives in pure functions, so the rules are tested without a UI; the `PageStrip`
composable only animates to their results. It draws its own tiles from a `DocumentRegionDecoder`
inside telephoto's `zoomable`, the same on Android and desktop.

## Contents

| File | What it is |
| --- | --- |
| `DocumentStripLayout.kt` | `data class DocumentStripLayout(documents, viewportWidth, viewportHeight, zoom = 1f, gap = 0f)`: the geometry of several documents (Sheets) in one strip, with a gap between them. `StripDocumentShape(pageCount, pageAspect)` per document, `PagePosition(document, page)` and the global Page index with conversions both ways, per-Page and per-document queries, and `DocumentStripPosition(offset, focused)`. |
| `DocumentStripPolicy.kt` | The policy over a `DocumentStripLayout`, on global Pages: `turn`, `canTurn`, `placePage`, `resize`, `pageAfterDrag`, `focusAfterScroll`, and `panBounds`, the one place that says how far a pan may go. |
| `PageStripLayout.kt` | `data class PageStripLayout(pageCount, pageAspect, viewportWidth, viewportHeight, zoom = 1f)`: one Sheet's strip (`pageWidth`, `stripWidth`, `isWide`, `fullyVisibleCount`, `pageStart`, `isFullyVisible`, `pageUnderViewportCentre`, `clampOffset`). It is a one-document `DocumentStripLayout` with no gap underneath. |
| `PageStripPolicy.kt` | `TurnDirection`, `PedalKey.turnDirection`, `StripPosition(offset, focusedPage)`, and the single-document policy functions `turn`, `canTurn`, `placePage`, `resize`, `pageAfterDrag` and `focusAfterScroll`, each running the document-strip function on one document. |
| `DocumentStripRelayout.kt` | Internal `relayout`: where the strip sits when its documents change under the same viewport. |
| `DocumentStrip.kt` | `StripDocument` and the `DocumentStrip` composable: several documents in one strip, opened through a source a window at a time. |
| `DocumentStripState.kt` | `DocumentStripState`, `StripFocus` and `rememberDocumentStripState`: the state both strips run on. |
| `PageStrip.kt` | The `PageStrip` composable: a `DocumentStrip`'s internals over one document the caller opened. |
| `PageStripState.kt` | `PageStripState` (a `DocumentStripState` over one document) and `rememberPageStripState`. |
| `StripResize.kt` | Internal: the size the strip has settled at and the one it has now, and where it is drawn while they differ. |
| `StripSpot.kt` | Internal: where a strip is drawn, and where that is in a viewport of another size, at rest or during a Turn. |
| `StripFrame.kt` | Internal: the frame both strips share (keys, scroll semantics, the paging drag, telephoto) and the strip's content and tiles. |
| `RememberDocumentRegionDecoder.kt` | `rememberDocumentRegionDecoder(source, config)`: opens and closes the document for a strip, as a `DecoderState`. |
| `DecoderState.kt` | `DecoderState` (`Loading`, `Ready(decoder)`, `Failed(cause, retry)`) and `decoderOrNull`. |
| `MarginTrim.kt` | `MarginTrim` (`Off`, `Find`, `Known(margins)`), and internal: when a strip looks for margins and when it applies them. |
| `TrimmedPages.kt` | Internal: which part of each Page's tiles a trimmed document shows, and where; where a zoomed strip goes when a trim changes. |
| `StripTiling.kt` | Internal tiling maths: `sampleSizeFor`, `visibleRegion`, `tilesCovering`, `baseTiles`, `tileDestination`. |
| `TileCache.kt` | Internal: decodes, caches, cancels and drops tiles. |

## Using it

```kotlin
val decoder = rememberDocumentRegionDecoder(source, config.copy(pageNumber = null))
if (decoder is DecoderState.Failed) return ErrorMessage(decoder.cause, onClick = decoder.retry)
val state = rememberPageStripState(initialPage = 0, onFocusedPageChange = { page -> … })
PageStrip(state, decoder.decoderOrNull, onTap = { toggleControls() }, pageDescription = { "page ${it + 1}" })

// Several documents in one strip; the strip opens them itself.
val strip = rememberDocumentStripState(initialKey = entry.id, initialPage = 0,
    onFocusedChange = { key, page -> … })
DocumentStrip(strip, documents = entries.map { StripDocument(it.id, it.config, it.pageCount, LETTER_ASPECT) },
    source = source, onTap = { … }, pageDescription = { key, page -> … },
    placeholder = { key, state -> if (state is DecoderState.Failed) RetryButton(onClick = state.retry) })

// Turn controls drawn by the caller:
Button(enabled = state.canTurnForward, onClick = { scope.launch { state.turn(TurnDirection.FORWARD) } })
```

`source` is a `DocumentRegionDecoderSource` from `:common:pdf`: in an app, the platform
`DocumentRegionDecoderFactory` (`PdfRendererDocumentRegionDecoderFactory` on Android,
`PdfBoxDocumentRegionDecoderFactory` on desktop); in a test, any lambda that opens a fake. `rememberDocumentRegionDecoder` returns a `DecoderState`: `Loading`, `Ready(decoder)` or
`Failed(cause, retry)`; a failure to open is reported, never thrown, an `Error` such as a stack overflow
included. A null decoder means loading, and the strip
draws nothing. Any `DocumentRegionDecoder` works,
for example a flat-colour fake in tests.

To show part of a file, give its config a `pageRange` (`:common:pdf`). The strip treats the range as a
whole document: Turns, focus and `pageDescription` count from the range's first Page and stop at its ends.
Ranges of one file can be documents of the same strip, overlapping ones included; give each its own `key`,
and hint the range's Page count and aspect, not the file's. A range that isn't in the file is a
`DecoderState.Failed`.

### Public API

```kotlin
@Composable fun PageStrip(state: PageStripState, decoder: DocumentRegionDecoder?, onTap: () -> Unit,
    modifier: Modifier = Modifier, pageDescription: (Int) -> String = { "page ${it + 1}" },
    snapToPages: Boolean = true, onMove: () -> Unit = {},
    trim: MarginTrim = MarginTrim.Off, onMarginsFound: (PageMargins) -> Unit = {})

sealed interface MarginTrim { Off; Find; Known(margins: PageMargins) }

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

data class StripDocument(key: Any, config: PdfConfigById, pageCount: Int, pageAspectHint: Float,
    trim: MarginTrim = MarginTrim.Off)
data class StripFocus(key: Any, page: Int)
val DEFAULT_DOCUMENT_GAP: Dp   // 16.dp
@Composable fun DocumentStrip(state: DocumentStripState, documents: List<StripDocument>,
    source: DocumentRegionDecoderSource, onTap: () -> Unit, modifier: Modifier = Modifier,
    pageDescription: (key: Any, page: Int) -> String = { _, p -> "page ${p + 1}" },
    gap: Dp = DEFAULT_DOCUMENT_GAP, snapToPages: Boolean = true, onMove: () -> Unit = {},
    onMarginsFound: (key: Any, margins: PageMargins) -> Unit = { _, _ -> },
    placeholder: @Composable (key: Any, state: DecoderState) -> Unit = { _, _ -> })
@Stable class DocumentStripState {
    val focused: StripFocus?   // null until laid out with the focused key
    fun pageCountOf(key: Any): Int?   // as laid out: the hint, then the real count; null until laid out
    val isZoomed: Boolean; val canTurnForward: Boolean; val canTurnBackward: Boolean
    suspend fun turn(direction: TurnDirection); suspend fun resetZoom()
    companion object { const val LAST_PAGE: Int }   // Int.MAX_VALUE
}
@Composable fun rememberDocumentStripState(initialKey: Any, initialPage: Int,
    onFocusedChange: (key: Any, page: Int) -> Unit, maxZoom: Float = DEFAULT_MAX_ZOOM): DocumentStripState
```

The pure layout and policy, for one Sheet:

```kotlin
data class PageStripLayout(pageCount: Int, pageAspect: Float, viewportWidth: Float,
    viewportHeight: Float, zoom: Float = 1f)   // pageWidth, stripWidth, isWide, fullyVisibleCount,
                                               // pageStart, isFullyVisible, pageUnderViewportCentre, clampOffset
enum class TurnDirection { FORWARD, BACKWARD }
val PedalKey.turnDirection: TurnDirection
data class StripPosition(offset: Float, focusedPage: Int)
fun turn(layout: PageStripLayout, offset: Float, focusedPage: Int, direction: TurnDirection): StripPosition
fun canTurn(layout: PageStripLayout, offset: Float, focusedPage: Int, direction: TurnDirection): Boolean
fun placePage(layout: PageStripLayout, page: Int): StripPosition
fun resize(old: PageStripLayout, oldOffset: Float, new: PageStripLayout, focusedPage: Int): StripPosition
fun pageAfterDrag(layout: PageStripLayout, offset: Float, focusedPage: Int, velocity: Float,
    flingVelocity: Float): StripPosition
fun focusAfterScroll(layout: PageStripLayout, previousOffset: Float, newOffset: Float, focusedPage: Int): Int
```

and for several Sheets in one strip (the single-Sheet functions are these with one document):

```kotlin
data class StripDocumentShape(pageCount: Int, pageAspect: Float)
data class PagePosition(document: Int, page: Int)
data class DocumentStripPosition(offset: Float, focused: PagePosition)
data class DocumentStripLayout(documents: List<StripDocumentShape>, viewportWidth: Float,
    viewportHeight: Float, zoom: Float = 1f, gap: Float = 0f) {
    val zoomedGap: Float; val pageCount: Int; val stripWidth: Float
    fun globalIndex(position: PagePosition): Int; fun positionOf(page: Int): PagePosition
    fun isWide(document: Int): Boolean; fun fullyVisibleCount(document: Int): Int
    fun documentStart(document: Int): Float; fun documentEnd(document: Int): Float
    fun pageWidth(page: Int): Float; fun pageStart(page: Int): Float   // page = global index
    fun isFullyVisible(page: Int, offset: Float): Boolean
    fun pageUnderViewportCentre(offset: Float): Int
    fun offsetBounds(): ClosedFloatingPointRange<Float>
    fun offsetBoundsWithin(document: Int): ClosedFloatingPointRange<Float>
    fun clampOffset(offset: Float): Float; fun clampOffsetWithin(document: Int, offset: Float): Float
}
fun panBounds(layout: DocumentStripLayout, focused: PagePosition): ClosedFloatingPointRange<Float>
fun turn(layout: DocumentStripLayout, offset: Float, focused: PagePosition, direction: TurnDirection): DocumentStripPosition
fun canTurn(layout: DocumentStripLayout, offset: Float, focused: PagePosition, direction: TurnDirection): Boolean
fun placePage(layout: DocumentStripLayout, position: PagePosition): DocumentStripPosition
fun resize(old: DocumentStripLayout, oldOffset: Float, new: DocumentStripLayout,
    focused: PagePosition): DocumentStripPosition
fun pageAfterDrag(layout: DocumentStripLayout, offset: Float, focused: PagePosition, velocity: Float,
    flingVelocity: Float): DocumentStripPosition
fun focusAfterScroll(layout: DocumentStripLayout, previousOffset: Float, newOffset: Float,
    focused: PagePosition): PagePosition
```

### Several documents in one strip

The `DocumentStripLayout` functions hold the rules for a strip of several Sheets. `DocumentStrip`
runs on them, and `PageStrip` is the same composable's internals over one document with no gap.

- Each document's Pages sit edge to edge, sized as one Sheet's are, so Pages of documents with
  different aspects differ in width. `gap` sits only between documents, in unzoomed units, and is
  zoomed like the Pages.
- The policy works on global Pages: a forward Turn on a document's last Page lands on the next
  document's first Page, a backward Turn on a first Page on the previous document's last, and a
  paging drag crossing into another document is its one Page. The strip's ends stop as a Sheet's do.
- Narrow or wide is decided by the Focused page's document (`isWide(document)`), so in a strip that
  mixes portrait and landscape Sheets, paging and the zoomed pan bound switch on and off as the focus
  crosses documents. A Turn's even/odd
  placement uses the target's document; with an even number fitting it centres the target's own
  edge on the side the Turn came from, so a gap never cuts the target off.
- "Fully visible" counts the gap, and a viewport centre in a gap belongs to the nearer Page.
- `panBounds` clamps every pan, resize and Turn: zoomed in a viewport narrow for the Focused page's
  document, to that document's span; otherwise to the whole strip. `focusAfterScroll` takes its
  offsets as given, so the caller clamps a pan first.
- `resize` keeps the strip point under the centre at the same fraction of the same document (or
  gap), so it holds when only some documents' Pages change width.

### Behaviour

- Paging: with `snapToPages` on (the default), a narrow viewport (a Page fills its width, as in
  portrait, so `PageStripLayout.isWide` is false) and the strip not zoomed, horizontal movement locks
  to whole Pages, as a pager does. The strip follows one finger 1:1,
  clamped at its ends, and on release settles where `pageAfterDrag` says: the next or previous Page if
  the drag passed half a Page that way or the release was faster than 400 dp/s that way, otherwise back
  to the Focused page; never more than one Page per drag. The settle is a Turn's animation (250 ms,
  FastOutSlowIn), so a drag ends the way a key Turn does; the landing Page is focused as it starts,
  and a key pressed then Turns on from it. A press during a settle stops it where it is, and a drag
  carries on from there; a press that doesn't drag still counts as a tap (it calls `onTap`, and can
  start a double tap). When a pinch or a double
  tap ends unzoomed between Pages, the strip settles on the Page under the centre. Telephoto's one-finger
  pan is off while paging; pinch, double tap, quick zoom, taps and keys work as before.
- Otherwise (a wide viewport, zoomed in, or `snapToPages` off) swipes scroll freely, with telephoto's
  fling. Pinch on a touch screen, or the mouse wheel with ctrl, cmd or alt held, zooms the whole strip, up to `maxZoom`. (Compose Desktop delivers no trackpad pinch gestures.)
- Left/Right and PageUp/PageDown (`pedalKey` of `:common:ui:keyboard-focus`) Turn on key-down, also each time a
  held key repeats. A Turn animates for 250 ms and lands where `turn`
  says; its target is focused as it starts, and a Turn during another counts from where that one lands.
  A Turn while zoomed (`isZoomed`: more than 1% past the fitted size) only resets the zoom, then places
  the Focused page (the one under the centre) with `placePage`.
- The Focused page follows `focusAfterScroll` on every pan or zoom and `placePage(initialPage)` on
  opening; each change calls `onFocusedPageChange`. A resize never changes it.
- `onMove` is called when the reader moves the strip: as a drag or a pinch ends, and when the Focused page changes
  by a Turn, a fling or a semantic scroll, so one swipe can call it twice. Opening on a Page, a tap, the documents
  changing and a mouse wheel that stays on the Page don't call it.
- **Resizing.** The strip can be resized in every frame, as beside bars that slide in and out. Its Pages have the
  new size in that same frame. Unzoomed they stay whole and centred up and down; zoomed, the spot in the middle
  stays there. The Focused page never changes, and one that was whole is kept whole. Nothing is decoded on the way.
  - Each size is worked out from where the strip was before the first, not from the frame before. So back at its old
    size it is exactly where it was, also if it was reversed half-way or has rested at the other size, until the
    reader moves it.
  - How many Pages fit may change on the way. The strip then still keeps the point in the middle, as `resize` does
    when that number stays the same. Only when the viewport goes from narrow to wide or back, as in a rotation, is
    the Focused page placed with `placePage`.
  - The strip can rest between two Pages where a Page is narrower than the viewport, and then be resized so that
    one fills it. With paging on, it Turns onto the Focused page once it has settled.
  - A Turn, a fling, a drag and a pinch go on. A Turn lands where it would have at the size the strip has by then.
    What is under a finger stays there, as far as the strip reaches in one gesture: close to an end of the strip it
    can stop short of that end, or be there before the finger, until it settles.
  - Telephoto cancels all of those when its content changes size. So telephoto, and every rule here, keeps the size
    the strip last settled at, and the strip is only drawn at the size it has. It settles once the size has been
    still for 100 ms, no pointer is down and nothing moves. Only then are sharper tiles decoded, if they are needed.
- The strip asks for keyboard focus when first shown. Taps call `onTap` and a double tap zooms; the strip
  draws no controls. A control drawn over the strip must consume the release of each tap it handles,
  or the strip counts it too, and two quick taps on a button zoom the strip.
- Each Page is a transparent semantics node with `pageDescription(page)` as its content description,
  inside the zoomed content, so its bounds follow pan and zoom. The default description is English;
  an app passes its own localised text.
- The strip is announced as a horizontal scroller: a `horizontalScrollAxisRange` (the zoomed offset and its
  maximum) and a `scrollBy` action that pans like a drag, or while paging Turns one Page in the sign of
  its x. Accessibility services and UI automation (for
  example UiAutomator's `By.scrollable(true)`) find it by these.

### `DocumentStrip`

- It behaves as `PageStrip` does across the whole list: paging crosses from a document's last Page
  to the next one's first in one drag (one Page at most), a drag that ends short (in the gap, say)
  springs back, and keys and `turn` cross documents. The strip's ends stop. `gap` is in dp at the
  fitted size and zooms with the Pages.
- Zoomed in a viewport narrow for the Focused page's document, pans, flings and zooms stay inside
  that document; wide, or unzoomed, they cross the whole strip (`panBounds`). The strip hands
  telephoto the Focused page's document's span as its content, so telephoto clamps every pan itself.
  The span changes only between gestures and telephoto animations (telephoto re-bases its offset
  when its content moves), and the strip draws where it was, then moves telephoto back there. When
  the new span clamps the strip (a pinch that ended across two documents), it eases inside over
  150 ms rather than snapping; a finger coming down ends the ease. The announced scroll range is the
  span pans are confined to.
- **Focus by key.** The Focused page is a `StripFocus(key, page)`, saved with `rememberSaveable`, so
  keys must be saveable (a Long, an Int or a String). When `documents` changes, it is found again by
  its key and its centre stays where it was on screen (kept whole if it was). If its document is
  removed, the next document in the old order that remains is focused on its first Page, or else the
  nearest earlier one on its last. A key the strip has never laid out focuses the first document.
  Keys must be unique; a list with a repeated key throws `IllegalArgumentException`. When the list
  empties, nothing is focused, the Turn controls are off and a Turn does nothing; documents added
  later open as the strip first did.
- **Focus notices.** `onFocusedChange` reports the Page as `focused` resolves it, never a request
  such as `LAST_PAGE`. A change the strip makes while it is measured (its document removed, or a
  document opening shorter than the requested Page) is reported just after that measure pass, from
  an effect, so the callback never runs inside layout; notices arrive in order. Several changes
  within one measure pass are coalesced: only the last is reported. A notice still pending when the
  list empties is dropped, and a Page is not reported twice in a row (as when a document opens with
  exactly its hinted Page count).
- **The window.** The strip opens documents itself, through `source`, and only the Focused page's
  document, its neighbours in the list and any document on screen, plus the two documents that left
  the window last, so scrolling back and forth across its edge doesn't reopen them. Each open
  document has its own tile cache and base layer. A document that leaves those has its tile decodes
  cancelled and awaited, and only then is closed (`AutoCloseable.close`); its tiles go with it. A
  decoder the source hands back after its document has left is closed at once. Leaving the
  composition closes every document.
- **Hints.** Until a document opens, its place is sized from `pageCount` and `pageAspectHint`. When
  it opens, its real Page count and aspect win: the strip re-lays out and keeps the Focused page where
  it is on screen. A new shape waits while telephoto owns a gesture or an animation, whose offset
  would jump. `initialPage = DocumentStripState.LAST_PAGE` (or any Page past the end) opens on the
  document's last Page as it turns out to be, once it opens. A backward Turn or paging drag onto the
  hinted last Page of a document still opening lands on its real last Page the same way. A forward
  move out of a document still opening (or failed) is not held back: that could strand the reader on
  it, so it crosses at the hinted end.
- **Placeholders.** While a document in the window is opening or failed to open, `placeholder(key,
  state)` is drawn in its place (its whole span, its fitted Page height), panned and zoomed with the
  strip. `DecoderState.Failed.retry` opens it again. A failure is kept until that retry, so a failed
  document coming back into the window shows its failure rather than trying again by itself. The span
  is `pageCountOf(key)` Pages wide: a document that opened once keeps its real Page count. A
  document that is open but not yet laid out at its real shape shows as `Loading`.
- **Semantics.** One horizontal scroller, as `PageStrip`; every Page of an open document is a node
  described by `pageDescription(key, page)`. Pages of documents outside the window have no node.
- Pages of documents with different aspects are each centred vertically in the strip's height.

### Trimming the margins

With a `MarginTrim` a document's Pages are shown without their blank margins, and so larger. Off unless asked for.

```kotlin
var margins by remember(song) { mutableStateOf(store.marginsOf(song)) }   // a PageMargins, or null
PageStrip(state, decoder, onTap, trim = margins?.let { MarginTrim.Known(it) } ?: MarginTrim.Find,
    onMarginsFound = { margins = it; store.keepMargins(song, it) })
```

- **One trim for all of a document's Pages**, so the music has one size. `findMargins` of `:common:pdf` says what
  counts as blank, and has the known limits. In a `DocumentStrip` each document has its own `StripDocument.trim`.
- `Find` shows the whole Pages at once and looks for the margins in the background: only while the strip is at rest
  and none of its tiles are being decoded, one Page at a time over all its documents. A tile asked for meanwhile waits
  for one Page at most. The first layer of all Pages comes first, so a long document takes about twice as long as that
  layer does.
- It is cancelled when the document leaves the window or the strip, and starts again from the first Page the next
  time. What was found is kept with the strip's state of that document, and `onMarginsFound` is called once.
- `Known` trims from the first frame, a document's placeholder too, and looks for nothing. `pageAspectHint` is always
  of the whole Page. Keep margins by file, Page range and version: for another file they could cut music.
  `PageMargins` throws when it is made of numbers that aren't margins (negative, or leaving nothing), so check what
  comes out of a store first, and use `Find` if it is wrong.
- **When the trim arrives**, it waits until no finger is down, nothing moves the strip, its size is still and it isn't
  zoomed. The Focused page then stays focused and where it is on screen, or on its Page while paging. It is one step,
  not an animation. The tiles are the same with and without a trim, so the Page is never blank on the way.
- **Turned `Off` while open**, the whole Pages are back once the strip is at rest, zoomed too: then the spot in the
  middle of the viewport stays there, at the same zoom. Turning it on again while zoomed waits for the fitted size.
- The margins belong to the document under its wrappers (`DocumentRegionDecoder.original`), so a change of paper keeps
  them. A document that is opened again has another `original`: a `PageStrip` with `Find` then shows whole Pages and
  looks again, so pass what was found as `Known`. A `DocumentStrip` goes by the document's key and config instead.
- A trimmed Page has another aspect, and `isWide`, `fullyVisibleCount` and all else here go by that.

## Coordinates

- `pageAspect` is a Page's `width / height`. At zoom 1 a Page is `min(viewportWidth, viewportHeight *
  pageAspect)` wide, and Pages sit edge to edge with no gaps. In a `DocumentStripLayout` each
  document uses its own `pageAspect`, and `gap * zoom` separates consecutive documents.
- Every length and offset is in **zoomed** strip coordinates: Page widths are multiplied by `zoom`,
  and an offset is the zoomed strip x at the viewport's left edge.
- Offsets are clamped to `[0, stripWidth - viewportWidth]`. A strip no wider than the viewport is
  centred, which shows up as the negative offset `-(viewportWidth - stripWidth) / 2`.
- Pages are 0-based.
- The composable hands telephoto the strip at its fitted size, top-left aligned and unscaled, so
  telephoto's `contentTransformation` maps directly: `zoom = scale.scaleX`, `offset = -offset.x`. The
  strip applies the transformation itself (`autoApplyTransformations = false`): right after it settles at another
  size it draws itself where it was, ahead of telephoto, and then moves telephoto there in the next frame.
- The strip reads that transformation while a wrapper node places its content, and its layer block only copies
  the values. Compose fills in every layer through one shared scope, and reading a stale derived state in a layer
  block can run another layer's block half-way: the strip then took that layer's alpha and stayed invisible. The
  wrapper's only child is the layout that holds the Pages, so a pan doesn't place each Page again.

```kotlin
val layout = PageStripLayout(pageCount, pageAspect, viewportWidth, viewportHeight)
var position = placePage(layout, requestedPage)                       // opening
position = turn(layout, position.offset, position.focusedPage, TurnDirection.FORWARD)
val focus = focusAfterScroll(layout, previousOffset, newOffset, position.focusedPage)
position = resize(layout, position.offset, resizedLayout, position.focusedPage) // each resize frame
```

## Tiling

- The decoder's virtual image is the whole strip. `virtualPxPerScreenPx = imageSize.height /
  (fittedStripHeight * zoom)`, and the sample size is the largest power of two at most that, at least 1.
- A base layer of one tile per Page, at the sample size that brings a Page within 512 px, is decoded
  once and always drawn, so a pan never shows blank.
- When the zoom needs a finer sample size than the base layer's, the visible region (from the
  transformation, plus a quarter-tile margin) is covered by a fixed grid of 512-px tiles
  (`512 * sampleSize` virtual px each), drawn over the base layer.
- Each tile is drawn with its edges snapped to whole screen pixels through the current pan and zoom
  (`tileDestination`): an edge between pixels would be antialiased by both tiles that share it,
  showing a faint seam when zoomed. Neighbouring tiles share each snapped edge, so they meet with no
  gap or overlap, each within half a screen pixel of its exact place.
- Tiles are cached by (region, sample size). Tiles that leave the screen are dropped and their decodes cancelled.
  When a zoom or a resize asks for another sample size, the old tiles are drawn until the new ones are decoded. A tile whose decode fails, with an `Error` too, is left out and
  isn't tried again while it stays wanted. The decoder decodes off the main thread.

## Module facts

- **Plugins:** `sage.kmp`, `sage.compose.kmp`, `sage.compose.uitest`
- **Targets:** Android + JVM
- **Source sets:** `commonMain`; pure tests in `commonTest`, Compose UI tests in `jvmTest` (mirrored
  to `androidDeviceTest`)
- **Dependencies:** `:common:pdf` (api; the decoder types), `:common:ui:keyboard-focus` (api; the keys a
  page-turning pedal sends), `me.saket.telephoto:zoomable` (pan and
  zoom). Telephoto is a dependency of this module only.

## Tests

- `commonTest` pins narrow and wide Turns with odd and even counts of fully visible Pages, clamping at
  both ends, short strips and one-Page Sheets, `canTurn` at the ends, focus after a scroll and while
  zoomed, the opening and rotation positions, `resize` (height-only changes, the centre kept, a whole
  Focused page held whole, a part-visible one left alone, clamping, a change in fitting Pages, zoomed),
  `pageAfterDrag` (return, half a Page, a fast release either way, one Page at most, the ends), and the
  tiling maths (sample size, visible region,
  tile grid coverage and edges, base layer, tile destinations meeting on whole screen pixels at
  non-integer zooms and pans).
- `commonTest` also pins strips of several documents: addressing, the gap in Page starts, in "fully
  visible", under the centre and in Turn placement, documents with different aspects, one-Page
  documents, Turns and drags across a document boundary (narrow and wide) and at the strip's ends,
  focus after a scroll across a boundary, the zoomed-narrow pan bound against the whole-strip one, and
  `resize` keeping the Focused page across a rotation. `PageStripParityTest` checks `PageStripLayout`
  and a one-document `DocumentStripLayout` (with and without a gap) against a copy of the
  single-document rules over a grid of Page counts, aspects, portrait and landscape viewports, zooms,
  offsets, directions and release speeds.
- `jvmTest` drives `PageStrip` over a flat-colour fake decoder in a desktop Compose UI test: opening
  on a Page, key Turns and their 250 ms animation, two quick Turns, `canTurn` at the ends and before
  loading, a zoomed key press (it resets the zoom and keeps the Focused page whole), a resize, an animated
  resize frame by frame (narrow and wide, from a Turn's position and after a part swipe: every frame where
  `resize` says from the first one, no snap at the end, `canTurnForward` steady), a Turn in flight during a resize,
  finer tiles
  when zoomed, focus after a swipe, taps, and the scroll semantics. Paging: a short drag springs back,
  half a Page or a fast fling Turns, a long drag Turns once, the last Page stays, a press catches a settle,
  a wide viewport, zoom and `snapToPages = false` still scroll freely, taps and double taps still work, a
  double tap out settles on a Page, and a semantic scroll Turns. `TileCacheTest` covers a tile wanted
  again while its old decode winds down, and one that stays until its replacement is decoded.
  `StripSlideUiTest` resizes the strip both ways over 20 frames, as sliding bars do: the strip ends where it was,
  moves steadily when another number of Pages fits, rests on a Page once it pages, carries a Turn on, is drawn in every frame, and decodes nothing
  on the way and each tile once at rest. It also covers
  `rememberDocumentRegionDecoder` opening, closing and reporting a failure to open.
- `jvmTest` drives `DocumentStrip` over a fake source that counts opens and closes and can fail or
  hold a document (`DocumentStripUiTest`): Turns, keys and paging drags across documents both ways,
  a drag into the gap springing back, the ends; zoomed pans stopping at the focused document's edges
  in a narrow viewport and crossing the gap in a wide one; a Turn while zoomed; the window of open
  documents with ten documents, narrow and wide, and closing on leaving; placeholders for loading and
  failed documents and the retry; a real Page count and aspect replacing the hints; adding and
  removing documents, the focused one included; a rotation; the semantics; opening on the last Page.
  `DocumentStripRelayoutTest` (`commonTest`) pins `relayout`.
- `DocumentStripLifecycleUiTest` covers what the strip opens, closes and reports: a decoder handed
  back after its document left, the window's slack and kept failures, an emptied list, closing only
  after decodes end, a document coming back while its last copy closes, a Page count arriving mid
  drag, save and restore with a `Long` key, leaving the composition, repeated keys, focus notices
  made while measuring, and backward moves into a document still opening.
  `DocumentStripPanBoundsUiTest` follows the switch of pan bounds frame by frame and the announced
  range; `PageStripOutOfRangeUiTest` a `PageStrip` opened past its last Page.
  `DocumentStripPageRangeUiTest` shows overlapping ranges of one file as separate documents, and a new
  range under the same key.
  `StripPressResizeUiTest` holds a press (and taps a placeholder's control) across a resize in a wide
  viewport, wider and shorter, and checks the strip ends where `resize` says with the focus kept, and
  that a press that pans stays where the pan left it. `StripGestureResizeUiTest` drags, flings, pinches, double taps,
  turns the wheel and scrolls by a distance before such a strip has settled, and checks that what was under the
  finger still is.
  `StripVisibleUiTest` opens a `PageStrip` and a `DocumentStrip` at a later Page, and saves, drops and restores
  them, beside layers that fade as the strip is laid out, and checks the Page's drawn colour: at once, and with
  the document or its tiles arriving late.
  `StripTrimUiTest` trims a made-up document: known margins from the first frame, the search after the tiles, its arrival
  at rest, on a later Page, zoomed, during a Turn, under a finger and in a strip of several documents, turning it off,
  a resize, and that the Pages meet without a seam.
  `StripMoveUiTest` pins what `onMove` reports and what it doesn't.
  `PagePlacementUiTest` checks that a drag, a Turn and a zoom don't place the Pages again.
