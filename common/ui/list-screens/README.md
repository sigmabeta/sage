# `:common:ui:list-screens`

> The Compose Multiplatform renderers for `:common:list` — `ListScreen`, `GridScreen`, `ReorderableScreen`.

The three pure Compose Multiplatform composables that turn a `ListStateActual`
(from `:common:list`) into a scrollable screen, plus the scroll-driven
pagination machinery and bottom-inset hook they share. It is an unsuffixed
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
  leadingItemCount)` (a live mirror of `source`, rebuilt whenever `source` changes, plus the
  drag bookkeeping; a finished drag calls `onReorder(from, to)` once, or not at all if the row
  ended where it began) and `ReorderableColumn(state, modifier, contentPadding, leadingContent,
  itemContent)` (the keyed `LazyColumn`, drag handle and haptics). `leadingContent` adds
  non-reorderable rows ahead of the draggable ones; declare how many in `leadingItemCount` so
  the reported indices stay relative to `source`. `ReorderMath.kt` holds the index arithmetic.
- **Adaptive host** — `AdaptiveListScreen.kt` renders a `ListScreen` or `GridScreen`
  from the state's `ColumnType` at a `WidthClass` you pass in, using `adaptiveLayoutFor`
  from `:common:list`. Zero or one column is a list, so a column wider than the
  width class no longer throws. It forwards its arguments unchanged; lifecycle
  effects, window measurement and insets stay with the caller. `WidthClassDp.kt` adds
  `WidthClass.fromDp(Dp)` and the optional `currentWindowWidthClass()`, which reads
  the window width (rounded to whole dp). An app that measures its content area
  calls `WidthClass.fromDp` itself instead.
- **Pagination** — `PaginationLazyState.kt` (an internal interface abstracting the
  slice of `LazyListState`/`LazyGridState` paging needs, with `asPaginationState()`
  adapters for each) and `PaginationEffects.kt` (the `snapshotFlow`-driven effects
  that emit `SageAction.LoadMoreRequested`/`LoadPreviousRequested` near the edges
  and re-pin the viewport when rows are prepended). Engaged only when
  `state.paginationType != PaginationType.None`.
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
which the screen ViewModel's reducer applies.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js` (Compose
  Multiplatform; no `androidMain` code)
- **Source set:** `commonMain`
- **SAGE/module dependencies:** `:common:appcomm`, `:common:list`, `:common:nav`,
  `:common:ui:components` (all `api`); plus `sh.calvin.reorderable` (`implementation`).
- **Tests:** `ListInsetsTest` pins the consumed-inset helper against injected
  non-zero insets and the `onConsumedWindowInsetsChanged` wiring in a composition.
