# `:common:ui:list-screens`

> The Compose Multiplatform renderers for `:common:list` — `ListScreen`, `GridScreen`, `ReorderableScreen` — plus the shared `ListDetailLayout`.

The pure Compose Multiplatform composables that turn a `ListStateActual`
(from `:common:list`) into a scrollable screen, the list-beside-detail layout and
detail placeholder for adaptive screens, plus the scroll-driven pagination
machinery and bottom-inset hook they share. It is an unsuffixed
shared UI module (composables, no `:api`/`:real` split); it depends on
`:common:list` for the state types it renders and on `:common:ui:components`
for the `ListModel`s it lays out (both `api`, so depending on this module alone
gives you the state and model types).

## Contents

- **Screen composables** — `ListScreen.kt` (single-column `LazyColumn`),
  `GridScreen.kt` (`LazyVerticalGrid` or, when `staggered`,
  `LazyVerticalStaggeredGrid`; unrolls `SectionListModel`/`HorizontalScrollerListModel`
  into the grid and computes per-item spans from `ListModel.columns`), and
  `ReorderableScreen.kt` (single-column `LazyColumn` with drag-to-reorder via
  `sh.calvin.reorderable`). Each takes a `ListStateActual`, an `ActionSink`, and
  an `itemContent` slot, fires `SageAction.Resume` on title change, and applies a
  content-padding built from the navigation-bar inset plus `LocalListBottomInset`
  (bottom) and `LocalListSideInsets` (start/end). The navigation-bar bottom inset is
  read net of the window insets ancestors already consumed
  (`Modifier.onConsumedWindowInsetsChanged`), so a scaffold that covers the bottom
  edge with its bottom bar or IME padding does not have the system navigation bar
  counted twice.
- **Reorderable parts** — `ReorderableScreen` is built from two pieces an app can use
  without the screen scaffold: `rememberReorderableListState(source, onReorder, listState,
  leadingItemCount, fixedItemCount)` (a live mirror of `source`, rebuilt whenever `source` changes, plus the
  drag bookkeeping; a finished drag calls `onReorder(from, to)` once, or not at all if the row
  ended where it began; if `source` changed during the drag, both are positions in the new `source`,
  and a drag whose row left the list sends nothing; a cancelled drag sends nothing and puts the rows
  back, see below) and `ReorderableColumn(state, modifier, contentPadding, leadingContent,
  itemContent)` (the keyed `LazyColumn`, drag handle and haptics). `leadingContent` adds
  non-reorderable rows ahead of the draggable ones; declare how many in `leadingItemCount` so
  the reported indices stay relative to `source`. `fixedItemCount`, which `ReorderableScreen` takes too, is
  for rows that are in the list itself: the first that many rows of `source` can't be dragged, and no row can
  be dragged onto or above them, so a drag that goes past them lands right below. The reported indices count
  them. Without it, an entry can be dragged among such rows, and an owner that answers with the list it already
  had sends nothing new, so the rows stay as they were dragged. `ReorderMath.kt` holds the index arithmetic.
  A drag is cancelled when the system takes the pointer (Android's `ACTION_CANCEL`: a back gesture, another
  window), when another gesture consumes it, or when the whole list leaves the composition while a row is held.
  There is no haptic tick then. A dragged row that scrolls out of view counts as dropped where it was. A drag of
  a row partly hidden above the list scrolls it into view first; releasing or cancelling before that scroll ends
  ends the drag and the row still finishes scrolling into view, without lifting it. The reorderable library reports
  a release and a cancel alike, so `ReorderableDragCancel.kt` observes the handle's pointer events to tell them
  apart.
- **Adaptive host** — `AdaptiveListScreen.kt` renders a `ListScreen` or `GridScreen`
  from the state's `ColumnType` at a `WidthClass` you pass in, using `adaptiveLayoutFor`
  from `:common:list`. Zero or one column is a list, so a column wider than the
  width class no longer throws. It forwards its arguments unchanged; lifecycle
  effects, window measurement and insets stay with the caller. `WidthClassDp.kt` adds
  `WidthClass.fromDp(Dp)` and the optional `currentWindowWidthClass()`, which reads
  the window width (rounded to whole dp). An app that measures its content area
  calls `WidthClass.fromDp` itself instead.
- **List/detail layout** — `ListDetailLayout.kt` holds `ListDetailLayout`,
  `listDetailLayoutFor` and `DetailPlaceholder`. `ListDetailLayout(widthClass, list,
  detail, modifier, listFraction = 0.45f, listMinWidth = 360.dp, listMaxWidth = 520.dp)`
  composes both panes side by side only at `WidthClass.EXPANDED`: the list pane takes
  the configured share of the available width clamped to the min/max bounds, a 1dp
  `outlineVariant` vertical divider, and the detail pane filling the rest. Below
  `EXPANDED` only `list` is composed; `detail` is not composed at all. Both panes fill
  the height and sit on the surface with no elevation or pane backgrounds. Traversal
  is list first then detail, and each pane scrolls on its own. The list pane pads the
  start horizontal window inset (both horizontal insets below `EXPANDED`); the detail
  pane pads the end inset. The layout owns those side insets, so it clears
  `LocalListSideInsets` for its slot content. `listDetailLayoutFor(widthClass, …)`
  is the pure decision returning a `ListDetailLayoutSpec` with `twoPane` and
  `listWidthFor(availableWidth)` for tests; `DetailPlaceholder(text)` is the centred
  `bodyLarge` `outline` empty-detail text with 24dp padding.
- **Pagination** — `PaginationLazyState.kt` (an internal interface abstracting the
  slice of `LazyListState`/`LazyGridState` paging needs, with `asPaginationState()`
  adapters for each) and `PaginationEffects.kt` (the `snapshotFlow`-driven effects
  that emit `SageAction.LoadMoreRequested`/`LoadPreviousRequested` near the edges
  and re-pin the viewport when rows are prepended; a scroll request that moves the
  list disarms that anchor). Engaged only when
  `state.paginationType != PaginationType.None`.
- **Prepend at the start** — `ListScreen` and `GridScreen` call `KeepStartOnPrepend` from
  `:common:ui:composables` (with `asPrependState()` adapters for the list, grid and staggered-grid
  states). On a non-paginated screen scrolled exactly to the start (first item at index 0,
  offset 0), rows prepended above the first row show at the start and the existing rows move
  along, instead of landing past the viewport through the lazy layout's key anchoring. A screen
  scrolled at all keeps its visible rows in place. Paginated list and non-staggered grid screens
  leave it off, so `PaginationEffects` still pins the first visible row when a previous page
  lands; the staggered grid has no `PaginationEffects` (pre-existing), so a paginated staggered
  grid gets neither behavior. The same effect keeps `HorizontalScroller` at its start.
- **Stay at bottom** — `StayAtBottomLazyState.kt` and `StayAtBottomEffect.kt` (`StayAtBottom`,
  with `asStayAtBottomState()` adapters for the list and grid states). On a non-paginated list
  or regular-grid screen whose state sets `staysAtBottom`, a viewport scrolled exactly to the
  bottom (off the top and unable to scroll further down) stays at the bottom when its rows
  change: the end of the content, less bottom padding, stays at the viewport's bottom edge, so
  in a grid a taller cell can end lower than the last item. Content that fits the viewport is
  treated as at the top, so the top rule wins; a replacement is ignored only when no key
  survives. Scrolled anywhere else, the visible rows stay in place. Paginated screens, staggered
  grids and `ReorderableScreen` ignore the flag; going to the end of a staggered grid can move
  visible items to another column. The effect cannot fire together with `KeepStartOnPrepend`
  because being at the bottom requires being scrolled off the top.
- **Scroll to a row** — `ListScreen`, `GridScreen` and `AdaptiveListScreen` take optional
  `scrollRequest: ListScrollRequest?` (from `:common:list`) and
  `onScrollRequestHandled: (ListScrollRequest) -> Unit` before `itemContent`. `dataId` picks the row
  the lazy layout really lays out, and that row goes to the top of the viewport (clamped near the end
  of the content). With `onlyIfHidden` the list moves only as far as it must: not at all when the row is
  wholly visible, by the shortest distance that shows it whole when an edge cuts it off (a row taller
  than the viewport goes to its top), and to the top when it is out of view. What lies under the
  before or after content padding (top margin, navigation bar, mini-player) is not counted as
  visible. The scroll comes before the focus and both agree on the place, so the list moves once.
  `focus` moves keyboard focus to the row's own focusable once it is composed, doing nothing if it has none, and drops the focus if the row leaves the
  list before it is laid out. `ScrollToRowEffect.kt` holds the effect and its
  `asScrollToRowState()` adapters for the list, grid and staggered-grid states. A request waits
  while its row is not in the rows yet. Without `onlyIfHidden` it runs in a `SideEffect` before the
  next measure, so it wins over a restored scroll position on the first layout. With `onlyIfHidden`
  it waits until the lazy layout has been measured with the current rows (a wrapper around the lazy
  container counts each measure after its child measured, even when the result is unchanged), then
  decides on that finished layout at the start of the next frame, never inside the measure itself;
  loading rows replaced by content, or a row moved to a new index, are therefore judged against where the rows really are. The callback fires once when the request is
  carried out or dropped and the caller must drop the request from its state there; until it does,
  the effect's saved handled id stops the request running again on recomposition or changed rows.
  That id is saved state, so it also survives restoration when the screen's state is kept by a
  `SaveableStateHolder`, and `AdaptiveListScreen` holds it above its list/grid switch. If the caller
  keeps the request and shows the screen again without kept state, the request can run again. A
  user scroll starting while a request waits drops the request. A request that moves the list
  disarms `PaginationEffects`' prepend anchor, so a previous page landing does not take the list
  back to the old first row. Screens with no request behave as before; `ReorderableScreen` does not
  take one.
- **Caller-owned position** — `ListScreen`, `GridScreen` and `AdaptiveListScreen` take an optional
  `scrollPosition: ListScrollPosition?` before `itemContent`. `ListScrollPosition(initialFirstVisibleItemIndex,
  initialFirstVisibleItemScrollOffset)` holds the first visible row's index and offset, not a
  `LazyListState` or `LazyGridState`, so one position can pass from a leaving list to an arriving
  one. A list composed with it starts there on its first layout (its first frame already shows that
  place), wins over the screen's own saved position, and writes its position back as it scrolls.
  Lists that share one position keep it in order of arrival: the latest still composed one owns it,
  and when it leaves the one before owns it again and its later scrolls are written. A list waits
  until a layout shows it at the held index and offset (in a grid, with the held cell in its first
  line). Loading rows, an error row or a short page may be too few to scroll that far, even when they
  outnumber the held index; until then nothing is written, and the place is applied again each time the
  rows change, before the first frame that shows them. Content that stays too short keeps the place
  held. A user scroll or a carried-out `ListScrollRequest` ends the wait early, and writing starts from
  then. Once the wait has ended the list writes whatever it shows, so a refresh that swaps the content
  for a few loading rows in the same list does write the clamped place; keep the content on screen while
  it refreshes to avoid that. While a list waits, the held place wins over `staysAtBottom`, the
  prepend rule and pagination's anchor. A waiting `ListScrollRequest` still runs after the
  position is applied (`onlyIfHidden` with `focus` focuses a visible row without moving the list).
  Staggered grids ignore `scrollPosition`. Without a position everything behaves as before.
- **Row placement** — `ListScreen` and `GridScreen` give each row `animatedRowModifier` from
  `:common:ui:composables`, so a focused row does not slide over the others when it scrolls out of
  view.
- **Pressed rows** — A press on a row that an edge cuts off gives it the focus and does not scroll the
  list, or the shelf the pressed card is in. Keys, `scrollRequest`, accessibility services, programs that
  request the focus and pressed text fields scroll as usual. This is `watchPresses` on the lazy layout and
  `staysWhenPressed` on its rows, from `:common:ui:composables`; `ReorderableColumn` has it as well, except
  for its `leadingContent`, whose rows the caller gives `staysWhenPressed` if they are clickable. A row with a
  scroller of its own needs `staysWhenPressed` inside that scroller too (see that module's README).
- **Edit rows** — `ListScreen`, `GridScreen` and `ReorderableScreen` wrap their rows in
  `KeepEditTextDrafts` from `:common:ui:composables`, so typed text in an `EditTextListModel` row
  lasts until the row leaves the list.
- **Insets** — `ListInsets.kt` (`LocalListBottomInset`, the own height of a floating
  bottom overlay such as a mini-player that scrollable content reserves; the system
  navigation bar is added separately, `SageNavScaffold` provides the overlay height,
  and it defaults to `0.dp`, plus `LocalListSideInsets`, the left/right insets for
  side cutouts and a landscape navigation bar; defaults to none, so the app's
  scaffold must provide it).
  `rememberConsumedWindowInsets()` returns a `ConsumedWindowInsetsState` whose
  `modifier` reports ancestor-consumed insets and whose `insets` feed the public
  `navigationBarBottomInset(consumed)` helper. The list screens attach the modifier
  themselves; another scrolling grid that builds its own content padding can attach
  the same modifier and read the same helper. When nothing is consumed the helper
  returns the raw navigation-bar bottom inset, preserving existing behaviour.

## Why depend on this module

Depend on `:common:ui:list-screens` to render a `:common:list` screen. It is the
view half of the pair: the screen's ViewModel (a plain `androidx.lifecycle.ViewModel`
contributed into Metro's ViewModel map — see `:common:list`) produces a
`ListStateActual`, this module draws it. A feature's screen composable picks one of
the three renderers based on its `ColumnType` (one column → `ListScreen`;
`Regular`/`Staggered` → `GridScreen`; drag-reorderable → `ReorderableScreen`),
passes its own `itemContent` to draw each `ListModel`, and lets the screen handle
scrolling, insets, and pagination signalling. The `reorderable` library is an
`implementation` detail — `itemContent` never sees a reorderable type, only a
`Modifier` drag handle and an `isDragging` flag.

## Using it

```kotlin
@Composable
fun SongListScreen(modifier: Modifier = Modifier) {
    val viewModel = metroViewModel<SongListViewModel>()
    val state by viewModel.uiStateActual.collectAsStateWithLifecycle()

    // Reserve space for the floating mini-player below the list.
    CompositionLocalProvider(LocalListBottomInset provides miniPlayerHeight) {
        when (val columns = state.columnType) {
            ColumnType.One -> ListScreen(
                state = state,
                actionSink = viewModel,    // the screen ViewModel implements ActionSink
                showDebug = false,
                sideMargin = 16.dp,
                modifier = modifier,
            ) { model, sink, debug, itemMod, padding ->
                ListItem(model, sink, debug, itemMod, padding)
            }

            is ColumnType.Regular -> GridScreen(
                state = state,
                actionSink = viewModel,
                showDebug = false,
                numberOfColumns = columns.numberOfColumns(WidthClass.MEDIUM),
                staggered = false,
                allowHorizScroller = false,
                sideMargin = 16.dp,
                modifier = modifier,
            ) { model, sink, debug, itemMod, padding ->
                ListItem(model, sink, debug, itemMod, padding)
            }

            is ColumnType.Staggered -> { /* GridScreen(staggered = true, ...) */ }
        }
    }
}
```

`SongListViewModel` is the Metro-contributed `ListViewModel` from `:common:list`'s
[Using it](../../list/README.md#using-it) example; its `viewModelScope` owns the
loading work.

`ReorderableScreen` has the same shape but its `itemContent` additionally
receives an `isDragging: Boolean` and a `dragHandle: Modifier` to attach to the
row's drag affordance; a completed drag emits one net `SageAction.Reorder(from, to)`
which the screen ViewModel's reducer applies. Both are positions in the whole of
`state.listItems`. When the list starts with rows that aren't entries, such as an
edit screen's Done and Rename, pass their number as `fixedItemCount`.

One pane is the default at every width, and the detail is a pushed screen. Only an app that meets the
exception in the [UI guidelines](../../../docs/ui-guidelines.md#one-pane-by-default) shows a detail beside
its list on wide windows. It wraps them in `ListDetailLayout` and gives the detail pane
`DetailPlaceholder` when nothing is selected:

```kotlin
ListDetailLayout(
    widthClass = currentWindowWidthClass(),
    list = { ListScreen(state, viewModel, false, 16.dp, Modifier, itemContent = ::itemContent) },
    detail = {
        selectedItem?.let { ItemDetail(it) } ?: DetailPlaceholder("Nothing selected")
    },
)
```

Below `EXPANDED` the `detail` slot is never composed, so the screen hosts the detail
another way (for example a pushed screen) while the layout keeps showing only the list.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js` (Compose
  Multiplatform; no `androidMain` code)
- **Source set:** `commonMain`; `jvmTest` (mirrored to `androidDeviceTest`, with desktop-only specs in
  `src/jvmTest/desktopOnly` and Android-only helpers in `src/androidDeviceTest`)
- **SAGE/module dependencies:** `:common:appcomm`, `:common:list`, `:common:nav`,
  `:common:ui:components` (all `api`); `:common:ui:composables` and `sh.calvin.reorderable`
  (`implementation`).
- **Tests:** `ListInsetsTest` pins the consumed-inset helper against injected
  non-zero insets and the `onConsumedWindowInsetsChanged` wiring in a composition.
  `ListDetailLayoutTest` pins the pure `listDetailLayoutFor` width-class and
  fraction/clamping decisions and exercises the composed panes, `.EXPANDED`-only
  detail slot and `DetailPlaceholder` centring in `runComposeUiTest`.
  `TopPrependTest` drives `ListScreen` and `GridScreen` (regular and staggered)
  through prepends at the top, partly scrolled and scrolled away, and checks a
  paginated list and regular grid keep pagination's anchoring.
  `StayAtBottomTest` drives `ListScreen` through appends, inserts, growing and removed last
  rows, taller-than-viewport rows, mid-drag and fling-in-progress appends, off-bottom drags and
  scrolls, content that grows past the viewport, replacement, prepends at the top and pagination;
  drives the regular grid through appends including a row filled one cell at a time and
  mixed-height rows, off-bottom scrolls, padding, pagination and flag-off appends; checks that
  the staggered grid ignores the flag; and checks the pure key rule.
  `ScrollToRowTest` drives the list, grid and staggered grid through scrolling to the top,
  `onlyIfHidden` on a live screen, with a bottom inset, on a restored screen whose position does
  and does not show the row, and after loading rows arrive or a row moves in the updated rows (list,
  grid and staggered grid), the last row, an unknown id, a row arriving later, once-only handling
  across recomposition, changed rows, restoring, showing again through a saveable state holder and
  an `AdaptiveListScreen` list/grid switch, a request over a restored position, a request into a
  previous page and one carried out while a page loads, a user drag while a request waits, and
  focus including a visible row and a row that leaves before it is focused.
  `ScrollToCutOffRowTest` sends `onlyIfHidden` requests for rows cut off at either edge, under the
  bottom padding and taller than the viewport, in the list, grid and staggered grid, and checks that
  a focused one moves once, that a held position follows and that a page landing above leaves it there.
  Each case also runs under `:testing:uitest-harness`, whose dispatcher resumes effects inside a measure.
  `ListScrollPositionTest` pins the caller-owned position: first-frame placement, writing on scroll,
  keeping the held place through loading rows, an error row, an empty list and a short page (in a list
  and a regular grid) and going there when enough rows arrive, asking for it once per change of rows, a
  user scroll or a scroll request winning while waiting, the held place winning over staying at the
  bottom, popping back during loading, winning over
  saved state, ownership returning in order of arrival, a visible `onlyIfHidden` focus request, and
  the list, regular grid and `AdaptiveListScreen` paths; it checks that a staggered grid ignores the
  position. `EditTextDraftUiTest` types in an edit row and changes panes, leaves the screen, scrolls and switches
  between list and grid, then closes and reopens the row. It also swaps a list's view model in place
  and shows one row in two lists at once. `ReorderableColumnTest` drags rows again
  after a move and across a list change, and ends drags in ways that could be taken for a cancel.
  `ReorderableScreenTest` cancels drags. `ReorderableFixedRowsTest` drags, throws and auto-scrolls entries
  towards fixed rows, one of them an edit field, and puts an entry back after a swipe. On the desktop the test library's `cancel()` does nothing, so both
  use `cancelTouch()`, which has a desktop version in `src/jvmTest/desktopOnly` and an Android one in
  `src/androidDeviceTest`.
  `PinnedRowScrollTest` focuses a row of each screen, takes it out of view and back by wheel,
  trackpad and scroll-to-index, and checks on every frame that it never shows where it should be
  off-screen. It also checks that a change of order still animates, that a row removed while
  focused leaves no state behind, and that scroll frames do not recompose the rows in view.
  Its wheel tests need Compose's scroll timeouts on the test clock, so the build sets
  `kotlinx.coroutines.main.delay` for `jvmTest` and the test sets the main dispatcher.
  `PressedRowTest` presses cut-off rows, cards and buttons with a mouse and by touch in the list, grid,
  staggered grid, reorderable list, a shelf and a row with its own scroller, and checks that nothing moves; then that keys, scroll
  requests, accessibility actions, focus requests and pressed text fields still scroll. It is desktop only
  because a touch does not give a row the focus on Android.
  `PinnedRowScrollTest` and `StayAtBottomTest` use desktop Skiko APIs and live in
  `src/jvmTest/desktopOnly`, so only `jvmTest` compiles and runs them.
