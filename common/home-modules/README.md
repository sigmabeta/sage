# `:common:home-modules`

> The shared contract for a modular Home screen: each module publishes a section, the screen keeps
> one slot per module, and each slot renders its own loading, content or error rows.

A Home screen is a list of independently loaded sections. This module supplies the module
interface, the per-section state and the pure functions that turn modules and their reports into
`ListModel` rows. It deliberately has no screen-level empty/error policy, no ViewModel, no DI
bindings and no random plan: those stay in the app that composes the screen.

## Contract

```kotlin
interface HomeModule {
    val id: String
    val priority: Int
    val showHeader: Boolean get() = true
    val singleItemAsCard: Boolean get() = false
    val keepHeaderWhenEmpty: Boolean get() = false
    val loadingType: LoadingType get() = LoadingType.COVER
    val loadingItemCount: Int get() = 6
    fun state(): Flow<LCE<HomeModuleSection>>
    fun onAction(action: SageAction) = Unit
}

data class HomeModuleSection(
    val title: String,
    val items: ImmutableList<ListModel>,
    val summary: ListModel? = null,
)

data class HomeSectionState(
    val id: String,
    val priority: Int,
    val lce: LCE<HomeModuleSection>,
    val showHeader: Boolean = true,
    val hasEmitted: Boolean = false,
    val singleItemAsCard: Boolean = false,
    val keepHeaderWhenEmpty: Boolean = false,
    val loadingType: LoadingType = LoadingType.COVER,
    val loadingItemCount: Int = 6,
)

fun Flow<HomeModuleSection?>.asSectionStates(id: String): Flow<LCE<HomeModuleSection>>
fun Flow<LCE<HomeModuleSection>>.asSectionStates(
    id: String,
    loadingFirst: Boolean = true,
): Flow<LCE<HomeModuleSection>>
```

All rows of all sections share one screen. `id` is unique within a plan: it keys the section slot,
its loading operation (`home.$id.load`) and its scroller id. Section titles must be distinct across
sections (a section header's dataId is the title's hash), and summary rows and lone full-width items
must have dataIds unique across sections too, not only within their own scroller: a duplicate
dataId makes the list state replace the whole screen with an error. `priority` orders sections,
lower first.

**Keep `state()` cheap.** Home collects every module's flow when the screen opens, so a module must
not pull the whole catalog and filter or shuffle it in memory. Push the filter, limit and any random
pick down into a bounded repository query.

### Building section states

`asSectionStates(id)` is the way a module builds `state()`. It owns the operation name
`home.$id.load` for the module's state flow, the same name its section's loading and error rows use,
so the two always agree.

- `Flow<HomeModuleSection?>.asSectionStates(id)` emits `LCE.Loading("home.$id.load")` first, then
  each section as `LCE.Content`; a `null` section becomes `LCE.Uninitialized` (nothing to show,
  without holding back the sections below). An ordinary failure becomes
  `LCE.Error("home.$id.load", error)`. A cancellation thrown by upstream that is not the
  collector's own is a failure too, so a started module's collection is not ended by it; the
  collector's own cancellation propagates.
- `Flow<LCE<HomeModuleSection>>.asSectionStates(id, loadingFirst = true)` does the same for a flow
  that already carries states: `LCE.Content` and `LCE.Uninitialized` pass through, `LCE.Loading` and
  `LCE.Error` carry `home.$id.load` (keeping the error), and a thrown failure or stray cancellation
  becomes `LCE.Error`. By default it emits `LCE.Loading` first exactly once, dropping an upstream
  leading `LCE.Loading` instead of showing two. Pass `loadingFirst = false` for a module that may
  turn out to have nothing to show and must stay hidden rather than flash placeholders: it emits
  nothing of its own first, so an `LCE.Uninitialized`-only upstream produces only
  `LCE.Uninitialized`, while an upstream opening `LCE.Loading` passes through once under this
  module's operation name. Failure handling and operation names are unchanged. The collector's own
  cancellation is not a failure.

Both overloads share the same failure handling: only the collector's own cancellation propagates. An
exception thrown by the collector itself is not caught or turned into the module's error; it
propagates out of the collection.

### Defaults and each choice

| Choice | Default | What it does |
|---|---|---|
| `priority` | — | `toSections()` sorts by it ascending and keeps the input order for equal priorities. |
| `showHeader` | `true` | Prepends a `SectionHeaderListModel(title)` to content and a header placeholder while loading. Set false when the content carries its own heading. |
| `singleItemAsCard` | `false` | By default a single item takes the full screen width. Set true when a lone item must still sit in a horizontal scroller. |
| `keepHeaderWhenEmpty` | `false` | By default a module whose content has zero items renders nothing at all (no header, no summary). Set true to keep its header and summary on screen. |
| `loadingType` | `LoadingType.COVER` | Placeholder shape for this module's loading rows. |
| `loadingItemCount` | `6` | Number of placeholders in this module's horizontal loading scroller. |
| `summary` | `null` | Optional row shown between the header and the items or scroller. |
| `onAction` | no-op | Receives every action the Home screen handles, after the screen's own handling, so a module can ignore updates nobody can see. |

### Rendering a section

`HomeSectionState.toListItems()` renders this section alone:

- **Uninitialized**: no rows.
- **Loading**: a section-header placeholder (when `showHeader`) followed by a horizontal scroller of
  `loadingItemCount` placeholders of `loadingType`. The operation name is `home.$id.load` (its header
  placeholder uses `home.$id.load.section.header`).
- **Error**: one `ErrorStateListModel` for this module only, with operation name `home.$id.load`.
- **Content**: the header (when `showHeader`), then `summary` if present, then:
  - **0 items**: nothing at all by default; header and summary when `keepHeaderWhenEmpty` is true.
  - **1 item**: that item full width by default; in a horizontal scroller when `singleItemAsCard` is
    true. The lone full-width item shares the screen with every other section's rows, so its dataId
    (and a summary's) must be unique across sections.
  - **2 or more items**: a `HorizontalScrollerListModel` with dataId
    `"home.$id.scroller".hashCode().toLong()`.

### Planning sections

- `Iterable<HomeModule>.toSections()` returns one `HomeSectionState` per module, sorted by priority
  (stable), each starting at `LCE.Uninitialized` with `hasEmitted = false` and the module's optional
  settings copied in.
- `ImmutableList<HomeSectionState>.withReport(id, lce)` replaces that one slot's `lce` and sets
  `hasEmitted = true`, leaving every other slot alone. It matches by `id` only, so an app that
  rebuilds its plan with the same ids must drop late reports from cancelled collectors itself (for
  example with a plan generation check), or a stale collector can overwrite a slot in the new plan.
  `hasEmitted` records that the module's flow published at least one value for this plan; it is true
  even when the report itself is `LCE.Uninitialized`, which is how a plan that is still starting is
  told apart from a module that genuinely resolved to nothing.

## Usage

Declare the app's screen state as a `ListState`, applying any screen-level empty or error policy of
its own before falling back to the per-section rows:

```kotlin
data class HomeState(
    val sections: ImmutableList<HomeSectionState> = persistentListOf(),
) : ListState() {
    override fun title(stringProvider: StringProvider) = TitleBarModel("Home", shouldShowBack = false)

    override fun toListItems(stringProvider: StringProvider): List<ListModel> =
        sections.flatMap { it.toListItems() }
}
```

Build each module's `state()` with `asSectionStates(id)`, whether the repository emits nullable
sections or states that already carry `LCE`:

```kotlin
class MostPlayedModule(
    override val id: String,
    override val priority: Int,
    private val repository: Repository,
) : HomeModule {
    // For a repository flow of HomeModuleSection?.
    override fun state(): Flow<LCE<HomeModuleSection>> =
        repository.mostPlayed(id).asSectionStates(id)

    // For a repository flow that already carries LCE<HomeModuleSection>, the other overload applies.
    // repository.mostPlayedStates(id).asSectionStates(id)

    // For a module that may turn out to have nothing to show, keep it hidden instead of
    // flashing placeholders before its first Uninitialized state arrives.
    // repository.mostPlayedStates(id).asSectionStates(id, loadingFirst = false)
}
```

Collect every module's flow in the screen's ViewModel, patching only that module's slot so a slow or
failed row never blocks the rows around it:

```kotlin
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
@ViewModelKey
@Inject
class HomeViewModel(
    private val modules: List<HomeModule>,
    override val stringProvider: StringProvider,
    override val analytics: Analytics,
    override val dispatchers: SageDispatchers,
) : ListViewModel<HomeState>() {
    override val screenIdentifier = AppScreenIds.HOME

    override fun initialState() = HomeState(sections = modules.toSections())

    init {
        sendAction(SageAction.InitNoArgs)
        modules.forEach { module ->
            module.state()
                .onEach { lce ->
                    updateState { state ->
                        state.copy(sections = state.sections.withReport(module.id, lce))
                    }
                }
                .runInBackground()
        }
    }

    override fun handleAction(action: SageAction) {
        modules.forEach { it.onAction(action) }
    }
}
```

If the ViewModel rebuilds its plan with the same ids, guard `withReport` with its own plan
generation check: `withReport` matches by id only, and a collector cancelled from the old plan can
still deliver a queued report that would otherwise overwrite a slot in the new plan.

## Extra ordering and visibility policies

A screen that needs more than priority order keeps those rules in the app as policies over the
`ImmutableList<HomeSectionState>` before it calls `toListItems()` on each section and flattens the
result:

- **Enum priorities.** Give each enum value a stable `Int` and map it to `HomeModule.priority`;
  `toSections()` sorts by that integer and keeps input order for ties.
- **A fixed leading section.** Reorder the section list (for example move the preferred id first)
  before flattening. If that section must scroll even with one item, set `singleItemAsCard` on its
  module or section.
- **Holding back sections after one that has not reported.** Scan in order and stop at the first
  section whose `hasEmitted` is false. Use `hasEmitted` rather than `LCE.Uninitialized`, because a
  module that resolved to nothing may also publish `Uninitialized` after emitting.
- **Hiding lower priorities while higher ones load.** While a section at a higher priority has
  `LCE.Loading`, omit sections below that priority until it settles.
- **Per-module placeholders.** Set `loadingType` and `loadingItemCount` on the module (or its
  section) to give one section its own placeholder shape and count.

Because every policy works on `HomeSectionState` and rendering is per section, an app can combine
these rules without changing the shared contract.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source set:** `commonMain`
- **SAGE/module dependencies:** `:common:appcomm`, `:common:ui:components` and
  `kotlinx-collections-immutable` (`api`); `:common:list` (`implementation`, for the standard
  loading and error row builders).
- **Tests:** every default, each rendering choice and their combinations, a failing module beside
  loaded and loading neighbours, `toSections` ordering, `withReport`, and distinct dataIds across
  several sections; `asSectionStates` on both overloads — loading first, a null section, content
  pass-through, operation names, a thrown failure, a stray cancellation, the collector's own
  cancellation, a single leading loading, `loadingFirst = false` (an `Uninitialized`-only upstream,
  one upstream opening `Loading`, failure and cancellation), and a collector-thrown exception
  propagating (`commonTest`).
