# `:common:ui:viewer-controls`

> The controls of a full-screen document viewer over `:common:ui:page-strip`: Turn buttons, app bars
> that hide by themselves and come back on a tap, keeping the screen on, the keys, and the error page
> with Retry.

It works over a `PageStrip` (one document) and a `DocumentStrip` (several), and reads an ordered list of
documents in one strip. What is being read and every text are the app's.

## Contents

| File | What it is |
| --- | --- |
| `ViewerControls.kt` | `ViewerControls`: when the bars and the buttons hide and come back, and when the screen is kept on. No Compose; the time is injected. Also its `ViewerControlsState` and `ViewerTimings`. |
| `ViewerAction.kt` | What the composables send: `ScreenTapped`, `TurnButtonTapped`, `TurnKeyPressed`, `StripMoved`, `ZoomChanged`. |
| `UiChromeVisibility.kt` | Whether the app's bars are shown, kept on the event bus: one per app. |
| `ViewerChrome.kt` | `ViewerChrome(visible)`: hides the shell's bars, and Android's system bars, for the viewer's screen. |
| `ViewerSurface.kt` | The black background, the place beside the bars, and the keys. |
| `ViewerStrips.kt` | `ViewerPageStrip` and `ViewerDocumentStrip`: a strip with its Turn buttons. |
| `ViewerDocumentList.kt` | `ViewerDocumentList`: an ordered list read as one `ViewerDocumentStrip`, which says which entry the reader is in and offers Retry and Skip on a document that failed to open. |
| `FailedDocumentOptions.kt` | What the app says about such a document. |
| `DocumentListPlace.kt` | `DocumentListPlace`: where the reader is in that list, and which entries are left out. No Compose. |
| `TurnButton.kt` | `TurnButton`: one Turn button. The strips draw their own; use it only in a preview or a screenshot that lays out stand-in Pages without a strip. |
| `TurnButtonOptions.kt` | The buttons' test tags and accessibility descriptions. |
| `ViewerError.kt` | A document that could not be opened: the app's message, Retry, and room for more buttons. |
| `ViewerPlaceholder.kt` | Keeps a `ViewerError` on the Page the reader is on, in a strip of several documents. |

## Behaviour

- **Bars.** They hide 1.5 s after the viewer is shown. A tap on the document, or on the error page, shows them
  for another 1.5 s; a tap while they are shown does nothing more. Turns never show them.
- **The Page follows the bars.** In every frame the strip has what the bars leave free, the shell's and the
  system's: its Pages shrink as the bars slide in and grow as they slide out, and with no bars they have the whole
  window. Once the bars have come and gone the strip is where it was, zoomed too, and a Turn or a fling goes on
  meanwhile. The Pages are scaled as they are, and decoded afresh only once the bars are at rest, if at all.
  Everything in the surface is clear of the bars, and an error page and the Turn buttons of the cutouts too. On
  Android the app's window must be edge to edge (`enableEdgeToEdge`, or `:android:ui:themes`' themed bars).
  Otherwise Android itself resizes it before version 15, in one step.
- **Turn buttons.** They fade 1 s after the bars hide. The bars coming back, a Turn (by button, key or
  pedal) and the end of a zoom show them again. A strip reports its zoom when it is first shown, so on
  opening they fade 1 s after that. A faded button still Turns. A button that can Turn no further is
  faint and disabled, and there are no buttons while the strip is zoomed.
- **Taps and drags.** A button answers taps only: a drag that starts on it moves the strip, and two quick
  taps Turn twice without zooming.
- **Keys.** Left/Right and PageUp/PageDown, which page-turning pedals send (`pedalKey` of
  `:common:ui:keyboard-focus`), Turn, a held key each time it repeats; Back and Escape are sent as `SageAction.DeviceBack`.
- **Screen.** While the viewer is shown and the app's setting is on, it holds the `:common:wakelocks`
  lock, and asks again at each tap, Turn, zoom and move of the strip: a swipe to another Page, a drag within a
  long or zoomed Page, or an accessibility service's scroll. Opening on a Page isn't one, nor is a mouse wheel
  that stays on the Page. It lets go when it is paused (the app goes to the
  background), closed, or covered by another route, and when the setting is turned off. The desktop
  has nothing to hold: bind `NoopWakeLockManager`.

## Using it

Once per app, on the main thread:

```kotlin
val bars = UiChromeVisibility(eventDispatcher).also(eventDispatcher::addEventSink)
```

The shell's host reports each route (`onRouteChanged` of `SageTabShell`) as
`SageEvent.NavigateSuccessTo(route)`. That is how a viewer knows at once that it has closed, and how the
bars come back for the next screen.

The view model owns the controls. It is an `EventSink` between Resume and Pause:

```kotlin
private val controls = ViewerControls(
    scope = viewModelScope,
    dispatchers = dispatchers,
    wakeLockManager = wakeLockManager,
    keepScreenOn = generalSettingsManager.getKeepScreenOn(),
    sendEvent = eventDispatcher.sendEvent,
    ownsRoute = { it == myRoute },
)
val controlsState = controls.state

// On main: handleAction(action) calls controls.handleAction(action), and so for events.
override fun onCleared() = controls.close()
```

The screen:

```kotlin
val barsVisible by bars.visible.collectAsState()
ViewerChrome(visible = barsVisible)

ViewerSurface(actionSink = viewModel) {
    val decoder = rememberDocumentRegionDecoder(source, config)
    val opened = decoder.decoderOrNull
    val paper = LocalPagePaper.current
    if (decoder is DecoderState.Failed) {
        ViewerError(
            failed = decoder,
            message = MyStringId.CANT_OPEN.text(),
            retryLabel = MyStringId.RETRY.text(),
            actionSink = viewModel,
        )
    } else {
        ViewerPageStrip(
            state = rememberPageStripState(initialPage, onFocusedPageChange),
            decoder = remember(opened, paper) { opened?.let { PagePaperDecoder(it, paper) } },
            controls = controlsState,
            actionSink = viewModel,
            scrollFreelyInPortrait = state.scrollFreely,
            pageDescription = { page -> … },
            turnButtons = TurnButtonOptions(
                previousDescription = MyStringId.PREVIOUS_PAGE.text(),
                nextDescription = MyStringId.NEXT_PAGE.text(),
            ),
        )
    }
}
```

Several documents, in place of the `ViewerPageStrip`:

```kotlin
ViewerDocumentStrip(
    state = strip,
    documents = documents,
    source = remember(source, paper) { PagePaperSource(source, paper) },
    controls = controlsState,
    actionSink = viewModel,
    placeholder = { key, state ->
        if (state is DecoderState.Failed) {
            ViewerPlaceholder(key, strip, documents) {
                ViewerError(
                    failed = state,
                    message = MyStringId.CANT_OPEN.text(),
                    retryLabel = MyStringId.RETRY.text(),
                    actionSink = viewModel,
                    controlsTakeFocus = false,
                )
            }
        }
    },
)
```

An ordered list to read from any entry. The view model keeps the place, by the entries' own ids:

```kotlin
var place = DocumentListPlace(entries.filter { it.canBeOpened }.map { it.id }, entryId = startId)

place = place.withEntries(ids)   // the list changed, or an entry came or went
place = place.focusOn(id)        // from onFocused; place.focused is the entry the reader is in
place = place.skip(id)           // from onSkip
```

```kotlin
ViewerDocumentList(
    documents = place.openable.map { id -> StripDocument(id, configOf(id), pageCountOf(id), aspectOf(id)) },
    initialKey = place.entryId,
    initialPage = 0,
    source = remember(source, paper) { PagePaperSource(source, paper) },
    controls = controlsState,
    actionSink = viewModel,
    onFocused = { key, page -> … },
    onSkip = { key -> … },
    failure = FailedDocumentOptions(MyStringId.CANT_OPEN.text(), MyStringId.RETRY.text(), MyStringId.SKIP.text()),
)
```

- **An entry is its id, never its document.** The same document can be in the list twice, and two entries can be
  Page ranges of one file (`PdfConfigById.pageRange`).
- The strip moves by itself, and the place follows it. `onFocused` also says where the strip first is, as one
  restored after the app was killed can be on another entry than the app's.
- Leaving out an entry beside the reader doesn't move them. Leaving out the one they are on moves them to the
  next, or to the previous if there is no next. `focused` is null until the strip says where it went.
- An entry that was skipped stays out, also if it leaves the list and comes back. A new `DocumentListPlace` has
  nothing skipped.
- With nothing `openable`, show the app's own end of the list in place of `ViewerDocumentList`.
- On a failed document, R and S retry and skip, and the strip has both as accessibility actions, as its buttons
  never take the keyboard focus.

- **The decoder supplies the paper.** The surface is black, the strips draw nothing behind a Page, and SAGE's PDF
  decoders leave the paper of a typeset Page transparent. Given one of those directly, a strip shows black ink on
  black. `PagePaperDecoder` and `PagePaperSource` come from `:common:ui:page-paper`, which the app adds itself.
- **Without the margins.** `ViewerPageStrip(trim = …, onMarginsFound = …)` shows the Pages without their blank margins,
  and so does `StripDocument(trim = …)` in the other two, which take `onMarginsFound` with the document's key. See "Trimming the
  margins" in `:common:ui:page-strip`'s README. It works with any paper and beside the bars.
- Pass every `ViewerAction` on to `ViewerControls.handleAction`, as above, rather than picking out some: a new one
  then works without a change in the app.
- Send `SageAction.Resume` and `Pause` with `ScreenLifecycleEffect` from `:common:ui:voyager`.
- An app whose navigation already answers `ShowUiChrome` and `HideUiChrome` with `SystemBarsBecameShown`
  and `SystemBarsBecameHidden` keeps doing so, and doesn't need `UiChromeVisibility`.
- In a `ViewerDocumentStrip`, a placeholder is as wide as all of its document's Pages. `ViewerPlaceholder` draws
  the `ViewerError` on one of them: the Page the reader is on, or the nearest to it, counting Pages
  as the strip lays them out (`DocumentStripState.pageCountOf`). Pass the error
  `controlsTakeFocus = false`, so the strip keeps the Turn keys, and `retryOnPageTap = false` when it has more
  buttons than Retry.
- What the app draws in a `ViewerSurface` stays clear of the bars by itself, a preview's stand-in for the strip
  too. Show a `ViewerError` in one as well, as it doesn't pad the shell's bars itself.
- A double tap on an error page doesn't zoom the strip.
- Pass `ViewerTimings` to run a UI test's timers faster.

## Module facts

- **Plugins:** `sage.kmp`, `sage.compose.kmp`, `sage.compose.uitest`
- **Targets:** Android + JVM, as `:common:ui:page-strip`
- **Source sets:** `commonMain`; `androidMain` hides the system bars, which `jvmMain` doesn't have
- **SAGE/module dependencies:** `:common:appcomm`, `:common:coroutines`, `:common:wakelocks`,
  `:common:ui:page-strip` (`api`); `:common:ui:components`, `:common:ui:composables`,
  `:common:ui:icons-real`, `:common:ui:keyboard-focus`, `:common:ui:list-screens`,
  `:common:ui:nav-scaffold`, `:common:ui:tab-shell` (`implementation`)
- **Tests:** in `commonTest`, on virtual time, `ViewerBarsTest`, `ViewerButtonsTest` and
  `ViewerScreenOnTest` pin the rules of `ViewerControls`, and `DocumentListPlaceTest` those of a place in a list. In `jvmTest` (mirrored to
  `androidDeviceTest`), `ViewerStripControlsUiTest` runs each spec over both strips, as does
  `ViewerScreenOnUiTest`, which swipes and scrolls under the real ten-minute lock, `ViewerErrorUiTest`
  covers the error page, `ViewerPlaceholderUiTest` the same in a strip, for a document of four Pages,
  `ViewerDocumentListUiTest` a list with a document twice and a broken one (focus, restoring, Retry and Skip),
  `ViewerPaperUiTest` checks that the ink of a transparent Page is legible on the surface through
  `:common:ui:page-paper` (a test-only dependency), and that a Page is trimmed on each paper, `ViewerChromeUiTest` the bars of the real
  `SageTabShell`, and `ViewerBesideBarsUiTest` that the Pages have what those leave free in every frame: whole, centred
  and not decoded on the way, as they were afterwards, zoomed too, and with a Turn, a fling or a swipe under way. Android's system bars come back only when the last viewer in the window that hides them has gone: `HideRequestsTest`
  (`commonTest`) pins the counting, and `HideSystemBarsDeviceTest` (`androidDeviceTest`) checks two
  overlapping viewers on a real window. `SystemBarsAfterViewerDeviceTest` takes each way out of a viewer in the
  real tab shell, in real time, and checks that the window no longer asks for hidden bars, at rest and after
  input. `PageBesideBarsDeviceTest` checks there that in
  each frame the Page has what the system's bars leave free too, and that the shell's bars move in step with them. The gate only compiles the device tests; run them on a connected device with `./gradlew :common:ui:viewer-controls:connectedAndroidDeviceTest`.
