# `:common:ui:search-screen`

> The Compose Multiplatform search screen: an adaptive results grid with a pill-shaped search field
> and a status-bar scrim laid over it.

An unsuffixed shared UI module. It draws; it owns no state. Pair it with the query logic in
[`:common:search`](../../search/README.md), or with any other source of text and rows.

## Contents

- **`SearchScreen`**: one `LazyVerticalGrid` with `GridCells.Adaptive(160.dp)` drawing every `ListModel`,
  the `SearchField` overlaid on top, and a gradient scrim under the status bar. A model whose `columns`
  is below one spans the whole grid (rows, headers); the others take the lanes they declare. The grid
  scrolls back to the top when `query` is not the one it last showed. Rows are drawn by `itemContent`, which defaults to
  `:common:ui:composables`' `Content`.
- **`SearchField`**: back button, the text (with a hint while empty), a clear button while it is not.
  The caller passes the text, the hint and both icons' content descriptions as strings, and the three
  callbacks (`onValueChange`, `onClear`, `onBack`). It requests focus when first composed, except under
  `LocalInspectionMode` (previews, Paparazzi), where raising an IME crashes layoutlib. An optional
  `focusRequester` asks for the focus of the text itself.

## Behaviour worth knowing

- **Place.** The last query shown is saved with the grid's place, so coming back to the screen, or a recreated
  host, shows the results where they were. A query that changed while the screen was away starts at the top.
- **Late results.** A grid that rests at the top stays there when rows arrive above its first one, through
  `KeepStartOnPrepend` from `:common:ui:composables`. One the user has scrolled keeps its rows in place.
- **Arrow keys.** Down in the field goes to the first row below it that takes the focus, also when the grid is
  scrolled, and Up from the first row goes to the field. With nothing focusable in the grid, Down does what it
  does elsewhere. The text field hears each key first. This needs no set-up on Android (keyboard or D-pad); on
  the desktop and the web it needs the app's `arrowKeyFocus()` only for the moves between rows.
- **Focused rows clear the field.** A row that gets the focus other than by a press scrolls to below the field, not behind it. Inside
  a row the platform's own `LocalBringIntoViewSpec` applies.
- **Cursor.** A query that is set from outside (returning to the screen, a history entry) puts the cursor
  at its end. `onValueChange` is called only when the text changes, not for cursor moves.
- **Lagging text.** The field keeps what was typed and the cursor while the host's `text` catches up:
  earlier typed values coming back are ignored, and any other change is adopted. So a host can't refuse a
  keystroke by leaving `text` as it was, but can answer with a different text. The clear button empties
  the field at once; `onClear` must empty the host's text.
- **Side insets.** The grid pads its sides by `SCREEN_SIDE_MARGIN` (from `:common:ui:nav-scaffold`). Its
  content padding and the field both add `LocalListSideInsets` (from `:common:ui:list-screens`), so rows and
  the field clear a side cutout or a landscape navigation bar. Only the bottom of the navigation bar is added
  here, so the sides are not counted twice. The default is no insets: the app's scaffold provides the local.
- **Bottom inset.** The grid's bottom navigation-bar padding uses `:common:ui:list-screens`'
  `rememberConsumedWindowInsets()` and `navigationBarBottomInset(consumed)`, so insets an ancestor
  already consumed (a bottom bar, or the scaffold's IME padding above the keyboard) are subtracted
  from the bottom padding. With nothing consumed the raw navigation-bar bottom inset is used. Its
  bottom padding also adds `LocalListBottomInset` (from `:common:ui:list-screens`), the height of a
  floating bottom overlay such as `SageNavScaffold`'s mini-player slot, which the scaffold provides
  while the overlay is shown; the navigation bar is handled separately.
- **Focused rows.** Each row gets `animatedRowModifier` from `:common:ui:composables`, so a focused row
  does not slide over the others when it scrolls out of view.
- **Pressed rows.** A press on a row that an edge or the field cuts off gives it the focus without scrolling the
  grid (`watchPresses` from `:common:ui:composables`).
- **Scrim.** Light or dark is judged from the luminance of `MaterialTheme.colorScheme.background`, the
  scheme on screen, never from the system setting.

## Using it

```kotlin
SearchScreen(
    listItems = state.rows,
    query = state.query,
    hint = stringResource(Res.string.search_hint),
    clearContentDescription = stringResource(Res.string.clear),
    backContentDescription = stringResource(Res.string.back),
    onQueryChange = { pipeline.setQuery(it) },
    onClear = { pipeline.setQuery("") },
    onBack = { navigator.pop() },
    actionSink = viewModel,
)
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM, JS
- **SAGE/module dependencies:** `:common:appcomm`, `:common:ui:components`, `:common:ui:list-screens` (`api`);
  `:common:ui:composables`, `:common:ui:icons-real`, `:common:ui:nav-scaffold` (`implementation`)
- **Tests:** `SearchScreenTest` drives the real UI with `runComposeUiTest` on the JVM.
  `SearchScreenPinnedRowTest` focuses the first row, scrolls it out of view and back, and checks every
  frame that it stays off-screen. `SearchScreenPressedRowTest` presses a row that is cut off. `SearchFieldArrowKeysTest` checks which arrow keys leave the search box,
  `SearchScreenArrowKeysTest` the way between the box and the rows, and `SearchScreenPlaceTest` the place in the
  results across leaving, coming back and a recreated host. `SearchScreenLateResultsTest` adds a section above the
  results at rest, during the scroll back to the top, and after the user has scrolled.
