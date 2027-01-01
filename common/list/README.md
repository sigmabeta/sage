# `:common:list`

> The list/grid state machine — `ListState` → `ListStateActual`, driven by a screen ViewModel.

The shared abstractions every list- or grid-shaped screen is built on: an
abstract `ListState` you subclass to declare a screen's content, and a rendered
`ListStateActual` snapshot of immutable `ListModel`s. The state model is plain
Kotlin; each screen is driven by a `ListViewModel` — an `androidx.lifecycle.ViewModel`
— that the feature contributes into Metro's ViewModel map and its composable resolves
with `metroViewModel<…>()`. It is an unsuffixed shared module (interfaces + base
classes, no `:real`/`:di` split of its own) — consumers subclass `ListState` and
`ListViewModel`.

## Contents

- **Width class and layout choice** — `WidthClass.fromDp(Int | Float)` maps a width to
  COMPACT (below 600), MEDIUM (below 840) or EXPANDED; zero, negative and `NaN` are COMPACT.
  `adaptiveLayoutFor(columnType, widthClass)` is the pure decision between a single-column
  `AdaptiveLayout.List` and an `AdaptiveLayout.Grid(columns, staggered, allowHorizScroller)`.
  Zero or one column, a column wider than the width class, and a column width of zero or
  less are all a list.

- **Screen state** — `ListState.kt` (abstract base: subclass and override
  `title()` + `toListItems()`; `toActual()` renders, de-dupes via
  `checkForDupes`, and falls back to `ErrorStateListModel` on any throw;
  provides the `withStandardErrorAndLoading` / `sectionWithStandardErrorAndLoading`
  / `loading` / `error` helpers that turn an `LCE` into `ListModel`s).
  `ListStateActual.kt` is the rendered, immutable snapshot (`columnType`,
  `title`, `listItems`, `paginationType`, `staysAtBottom`) the UI consumes.
  `ListState.staysAtBottom` (default `false`) opts a non-paginated list or regular-grid screen
  into staying at the bottom when its rows change, and `toActual()` carries it through; content
  that fits the viewport counts as at the top, so a screen neither opens at the bottom nor starts
  following it until the user scrolls there. Only item changes are followed, and paginated
  screens, staggered grids and `ReorderableScreen` ignore it.
- **Scroll request** — `ListScrollRequest.kt` holds the immutable one-shot request a ViewModel can
  keep in its state and pass to a list or grid screen's `scrollRequest`: `dataId`, `onlyIfHidden`,
  `focus` and a unique `id` per request. The screen reports it carried out or dropped through its
  `onScrollRequestHandled` callback; drop the request from your state in that callback. Until you
  do, the screen remembers the handled id, and that saved state also holds across restoration when
  the screen's state is kept and across `AdaptiveListScreen`'s list/grid switch. See
  `:common:ui:list-screens` for what the screens do with it.
- **Screen view models** — `ListViewModel.kt`, the base a screen extends. It holds
  the typed `state`, renders it into `uiStateActual` off the main thread, coalesces
  `Resume`/`Pause`, sends one-shot `SageEvent`s through `uiEvents` with no replay, and
  runs loads in `viewModelScope` (see [What the base does](#what-the-base-does)).
- **Layout descriptors** — `ColumnType.kt` (`One` / `Regular` / `Staggered`,
  each computing `numberOfColumns(WidthClass)`), `WidthClass.kt`
  (`COMPACT`/`MEDIUM`/`EXPANDED` average widths), `PaginationType.kt`
  (`None` vs `Paginating` → `Standard`/`Reactive`, with `loadingType`/`pageSize`).
- **Paged window** — `PagedWindowController.kt` (opens a window over a paged
  source and grows it in both directions), `PagedWindow.kt` (the immutable value a
  `ListState` holds) and `PagedWindowItems.kt` (`PagedWindow.toListItems`). See
  [Paging](#paging).
- **Scheduling seams** — `SageScheduler.kt` (bundles `SageDispatchers`,
  a `CoroutineScope`, and a `DelayManager`), `DelayManager.kt`
  (`shouldDelay()` and `delayMillis()`, used by background loading to inject debug
  load delays; `DelayManager.NONE` never delays). `ListViewModel` builds the default
  scheduler and derivation dispatcher from an injected `dispatchers` value.
- **Free functions** — `ListUtils.kt` (`checkForDupes`, the `ifTrue` / `ifNotNull`
  `NoopListModel` guards used while building item lists, and
  `ListStateActual.getErrors()`). `ListRows.kt` holds the public row builders
  `loadingRows(operationName, …)` and `errorRows(operationName, error)` that `ListState`'s
  protected `loading`/`error` delegate to, for code outside a `ListState` subclass (such as a
  shared section contract) that builds the same standard loading and error rows. Given a `message`, a
  `retryLabel` and a `retryAction` too, `errorRows` shows the app's own text with a Retry button
  below it (see [Errors with Retry](#errors-with-retry)).

## Why depend on this module

Depend on `:common:list` to build a screen as a list or grid without
re-implementing state derivation, error/loading rendering, pagination
signalling, or column math. A feature's state type subclasses `ListState`, its
ViewModel turns that state into a `ListStateActual`, and the Compose layer in
`:common:ui:list-screens` consumes the result. This module owns the *logic*;
pair it with `:common:ui:list-screens` for the *rendering*. `LCE` comes from
`:common:appcomm`, which this module re-exports (`api`); `ListModel` comes from
`:common:ui:components`, which it does **not** re-export — add that dependency
yourself (see [Module facts](#module-facts)).

## Using it

The three pieces are the state, the ViewModel that drives it, and the composable
that renders it. The examples assume the feature module applies the
`sage.di` plugin (Metro) and depends on `metrox-viewmodel` for `@ViewModelKey`.

### 1. Declare the state

```kotlin
// 1. Declare the screen's content as a ListState subclass.
data class SongListState(val songs: LCE<List<Song>>) : ListState() {
    override val columnType = ColumnType.Regular(widthInDp = 160)

    override fun title(stringProvider: StringProvider) = TitleBarModel("Songs")

    override fun toListItems(stringProvider: StringProvider): List<ListModel> =
        when (val loaded = songs) {
            // Handle the error branch explicitly: see the caveat below.
            is LCE.Error -> error("songs", loaded.error)
            else -> loaded.withStandardErrorAndLoading { content.map(::songRow) }
        }
}
```

> **Error caveat.** `withStandardErrorAndLoading`'s `LCE.Error` branch currently resolves to the
> stdlib `error(...)`, which throws instead of returning an error row. `toActual()` catches that
> throw and renders its generic `"App Error Occurred"` fallback, so the operation name and the
> original throwable are lost. Route `LCE.Error` through the state's own
> `error(operationName, error)` helper before falling back to the standard helper, as above: it
> produces the `ErrorStateListModel` the helper was meant to build, with the operation name and
> throwable intact. This is a limitation of the current helper, not of the pattern.

#### Errors with Retry

`error(operationName, error)` has fixed English text and no way to try again. For the app's own words
and a Retry button, use `errorRows`:

```kotlin
is LCE.Error -> errorRows(
    operationName = loaded.operationName,
    error = loaded.error,
    message = stringProvider.getString(MyStringId.ERROR_LOAD_SONGS),
    retryLabel = stringProvider.getString(MyStringId.CTA_RETRY),
    retryAction = SongsAction.RetryClicked,
)
```

The ViewModel handles the action by loading again. The rows' ids come from the two texts, so a screen
that can show several of these at once gives each its own.

### 2. Drive it with a ViewModel

```kotlin
// 2. A ListViewModel, contributed into Metro's ViewModel map.
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
@ViewModelKey
@Inject
class SongListViewModel(
    override val stringProvider: StringProvider,
    override val analytics: Analytics,          // optional
    override val dispatchers: SageDispatchers,
    override val delayManager: DelayManager,    // optional; defaults to DelayManager.NONE
    private val repo: SongRepository,
) : ListViewModel<SongListState>() {

    // Optional, and needed for analytics: your app's AnalyticsScreenId.
    override val screenIdentifier = AppScreenIds.SONGS

    override fun initialState() = SongListState(LCE.Loading("songs"))

    init {
        sendAction(SageAction.InitNoArgs)
    }

    override fun handleAction(action: SageAction) {
        when (action) {
            SageAction.InitNoArgs -> loadSongs()
            is SongClicked -> emitEvent(AppEvent.OpenSong(action.id))
            else -> Unit
        }
    }

    private fun loadSongs() {
        repo.songs()                                    // Flow<List<Song>>
            .onEach { songs -> updateState { it.copy(songs = LCE.Content(songs)) } }
            .runInBackground()
    }
}

// The app's own events extend SageEvent; nothing requires SageEvent.NavigateTo's route string.
sealed class AppEvent : SageEvent() {
    data class OpenSong(val id: Long) : AppEvent()
}
```

An app with many screens usually puts the optional overrides in one subclass of its own.

Notes:

- Overriding `dispatchers` (and optionally `delayManager`) is enough for the base to
  build the scheduler lazily over `viewModelScope` and to derive `uiStateActual` on
  `dispatchers.computation`. Override `scheduler` only to replace that wiring, for
  example with a scope other than `viewModelScope`. Leave `dispatchers` `null` to
  keep the scheduler-less behavior: actions and updates run on the caller's thread
  and derivation uses `Dispatchers.Default`. Overriding `loadDelayMillis` still
  overrides the delay duration.
- `delayManager` defaults to `DelayManager.NONE`, so a screen with default wiring
  posts to main and loads on disk without delaying. A custom delay manager gates the
  delay with `shouldDelay()` and supplies its duration with `delayMillis()` (default
  `DEFAULT_LOAD_DELAY_MILLIS`, 5s); `shouldDelay()` false means no delay even when
  `delayMillis()` is positive.
- The overridable properties are read on first use, so a subclass may take them as
  constructor parameters and send an init action. Do not read them while a class
  between the screen and `ListViewModel` is being constructed.
- `@ContributesIntoMap` + `@ViewModelKey` contribute a **factory** to the
  app-scope graph's ViewModel map; they do not make the ViewModel a singleton.
  The instance lives in the screen's `ViewModelStore`, and `viewModelScope` is
  cancelled when that screen goes away.
- `sage.di` puts `:common:di` on the classpath for `AppScope`; the feature must
  add `metrox-viewmodel` itself for `@ViewModelKey`/`metroViewModel`.

### What the base does

| Concern | Behaviour |
|---|---|
| Rendering | `uiStateActual` is derived on `derivationDispatcher` (`dispatchers.computation`, or `Dispatchers.Default` when no dispatchers are injected), one state at a time and in order, so the latest state always wins. Only the opening state is derived by the first reader, so the first frame has something to draw. |
| State | `updateState` never loses an update. With a `scheduler` it is posted to main in call order; without one it applies at once. `updateStateNow` always applies at once. Updaters must not have side effects. |
| Actions | With a `scheduler`, `handleAction` is posted to main, so `init` may send an action. Without one it runs on the caller's thread; then an action sent from `init` runs before later properties are initialized. |
| `Resume`/`Pause` | Only changes of foreground state pass. The screens send `Resume` for every new title; those, and a `Pause` before any `Resume`, reach neither analytics nor `handleAction`. |
| Events | `uiEvents` has no replay. With no collector an event is dropped. A busy collector has one event waiting, and a newer one replaces it. |
| Loads | `runInBackground` collects on the scheduler's disk dispatcher (or `derivationDispatcher`), after `loadDelayMillis` when the delay manager says so. Without a scheduler there is no delay. |
| Clearing | Everything stops with `viewModelScope`, whatever scope the `scheduler` carries. Later actions are logged but not handled; no `Pause` is made up. |

- `DeviceBack` is an ordinary action: a screen handles it, or the host does.
- A title that arrives late does **not** pass as another `Resume`. An app that reports titles to its
  own chrome observes `uiStateActual`'s title, or overrides `sendAction`, which sees every action
  before the rules above, and calls super.
- A title change while the screen is paused still sends `Resume`, and the base cannot tell it from
  the host's.

### 3. Resolve and render it

```kotlin
@Composable
fun SongListScreen(modifier: Modifier = Modifier) {
    val viewModel = metroViewModel<SongListViewModel>()
    val state by viewModel.uiStateActual.collectAsStateWithLifecycle()

    ListScreen(
        state = state,
        actionSink = viewModel,          // the ViewModel is the ActionSink
        showDebug = false,
        sideMargin = 16.dp,
        modifier = modifier,
    ) { model, sink, debug, itemModifier, padding ->
        SongRow(model, sink, debug, itemModifier, padding)
    }
}
```

`metroViewModel<…>()` works because the app installs the contributed
`metroViewModelFactory` through `LocalMetroViewModelFactory`; there is no
per-screen graph accessor.

## Paging

`PagedWindowController` owns the window of a `PaginationType.Standard` screen. It needs a
`CoroutineScope`, not a ViewModel. The screen supplies a fetch and an id, embeds the window in its
state, and renders it:

```kotlin
data class SongListState(
    val window: PagedWindow<Song> = PagedWindow(),
) : ListState() {
    override val paginationType = PaginationType.Standard(LoadingType.TEXT_CAPTION, PAGE_SIZE)

    override fun toListItems(stringProvider: StringProvider) = when (val loaded = window.content) {
        is LCE.Error -> error("songs", loaded.error)
        is LCE.Content if loaded.data.isEmpty() -> listOf(emptyState(stringProvider))
        is LCE.Content -> window.toListItems(paginationType, "songs") { _, song -> songRow(song) }
        is LCE.Loading, LCE.Uninitialized -> loading("songs")
    }
}

// In the ViewModel:
private val paging = PagedWindowController<Song>(
    scope = viewModelScope,
    operationName = "songs",
    pageSize = PAGE_SIZE,
    idOf = { it.id },
) { offset, limit -> withContext(dispatchers.disk) { LCE.Content(repo.songs(offset, limit)) } }

init {
    paging.windows.onEach { window -> updateState { it.copy(window = window) } }.launchIn(viewModelScope)
    paging.open()
}

override fun handleAction(action: SageAction) {
    if (paging.handleAction(action)) return // Init*, LoadMoreRequested, LoadPreviousRequested
    // the screen's own actions
}
```

What the tests pin:

| Situation | Result |
|---|---|
| A trigger while any page is in flight | Dropped. One request runs at a time, in either direction |
| A row whose id is already present | Dropped; an append keeps the copy on screen, a prepend the fetched one |
| A later page fails, throws, or is `Loading`/`Uninitialized` | Rows stay, the loading flag clears, the next trigger retries the same page |
| The first page fails or throws | `content` is the error; `open` retries |
| The first page is `Loading`/`Uninitialized` | Stays loading until `open` is called again |
| A page is short or empty | Paging ends in that direction |
| A full page has no new rows | Paging continues past it on the next trigger; up, it ends at zero |
| A source ignores the offset | One request per trigger, never one by itself |
| `open` while a page is in flight | That request is cancelled and its result ignored, even if it ignores cancellation |
| The scope is cancelled | Never an error; rows stay |
| `fetch` throws an `Error` | Reported as a failed page; rows stay and the loading flag clears |
| An offset or page number out of range | Clamped; `offset + limit` never exceeds `Int.MAX_VALUE` |

Offsets count the rows fetched, not the rows kept, so `end` can exceed `start` plus the row count.
`start + index` is a row's position in the source only while the source returns no duplicates.

Every member may be called from any thread. State is one immutable value replaced by
compare-and-set, with no locks and no assumed dispatcher. `fetch`, and the merging of its rows, run
in the scope's context, so `fetch` moves its own blocking work elsewhere.

The list screens emit a paging trigger when the scroll position *enters* an edge. A dropped trigger,
or a failed page, is retried when the user leaves that edge and returns.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source set:** `commonMain`
- **SAGE/module dependencies:** `:common:appcomm`, `:common:analytics`,
  `:common:coroutines`, `:common:logging`, `:common:nav`, `:common:ui:strings`
  (all `api`), `:common:ui:components` (`implementation`); plus
  `kotlinx-collections-immutable` and `androidx.lifecycle:lifecycle-viewmodel` (`api`).
- **Why lifecycle-viewmodel is here and not in a module of its own:** `ListViewModel` is the base
  of every screen built on this module, and the artifact is small (its dependencies are a few
  androidx utilities and coroutines; no Compose) and published for every target this module has, JS included.
- **Tests:** rendering, updates, foreground coalescing, analytics, events, background loads and
  clearing of `ListViewModel`, in virtual time (`commonTest`) and on real threads (`jvmSharedTest`).
  `ListStateTest` pins that `toActual()` carries `staysAtBottom` and that it defaults to false.
  `ListRowsTest` pins the public `loadingRows`/`errorRows` builders, the one with Retry included, and the `ListState`
  `loading`/`error` helpers that delegate to them.
- **What is re-exported:** the `api` dependencies above are on your compile
  classpath transitively — including `LCE`/`SageAction`/`ActionSink` from
  `:common:appcomm` and `StringProvider` from `:common:ui:strings`.
  `:common:ui:components` is only an `implementation` detail here, so
  `ListModel` — the type `ListState.toListItems()` returns — is **not** visible
  through this module. A consumer must add `:common:ui:components` to its own
  dependencies.
