# `:common:appcomm`

> SAGE's app-wide communication vocabulary — actions, events, and the LCE/state contracts that wire reducers to UI.

The shared type layer for SAGE's unidirectional data flow: the `SageAction`
inputs a screen sends to its reducer, the `SageEvent` outputs the reducer pushes
back to the host (navigation, snackbars, top-bar updates, etc.), the `LCE`
load/content/error envelope, and the sink/dispatcher interfaces that move them
around. It's a leaf-ish `:api`-style module — pure types and `fun interface`s,
no implementations — so any module that participates in the action/event loop
can depend on it without pulling in UI or platform code.

## Contents

| File | What it is |
| --- | --- |
| `SageAction.kt` | `open class SageAction` hierarchy: the inbound user/system intents a reducer handles (`Init*`, `Resume`/`Pause`, back, search, pagination `LoadMore/PreviousRequested`, `Reorder`, form field changes/done, inline edit/confirm rows, snackbar/notif callbacks). |
| `SageEvent.kt` | `open class SageEvent` hierarchy: the outbound effects a reducer emits — `NavigateTo`/`NavigateBack`, `ShowSnackbar` (+ `SnackbarActionDetails`), `UpdateTitle`, UI-chrome/system-bars toggles, `ClearNotif`, screen-on timer. Carries a `source` string. |
| `SageState.kt` | Marker `interface SageState` implemented by per-screen state types. |
| `LCE.kt` | `sealed class LCE<out T>`: `Uninitialized` / `Loading(operationName)` / `Content(data)` / `Error(operationName, error)`. |
| `LceHelpers.kt` | `Flow<T>.asLce(operation)`, `suspend lceOf(operation) { }`, and the `isTerminal()` / `hasContent()` predicates. See [Producing LCE](#producing-lce). |
| `ActionSink.kt` | `fun interface ActionSink { sendAction(SageAction) }` — where a screen pushes its actions. |
| `EventSink.kt` | `fun interface EventSink { sendEvent(SageEvent) }` — a consumer of events. |
| `EventDispatcher.kt` | `interface EventDispatcher`: a `sendEvent` lambda plus add/remove of `EventSink`s — the fan-out hub. |
| `GenericAction.kt` | `@Serializable data class GenericAction` — a flattened (type + id/string args) action payload for serialization (e.g. deep links, snackbar CTAs). |

## Why depend on this module

Depend on `:common:appcomm` whenever your module produces or consumes SAGE
actions/events — reducers, ViewModels, navigation hosts, snackbar/notification
plumbing, analytics. It is the common currency that lets those pieces talk
without depending on each other. Higher layers (`:common:analytics`, feature
modules) `api`-expose it so their callers inherit the vocabulary.

## Using it

```kotlin
class MyReducer(private val events: EventDispatcher) {
    fun reduce(action: SageAction): LCE<MyState> = when (action) {
        is SageAction.InitWithId -> {
            events.sendEvent(SageEvent.UpdateTitle(title = "Item ${action.id}", source = "MyReducer"))
            LCE.Loading("load-item")
        }
        SageAction.DeviceBack -> {
            events.sendEvent(SageEvent.NavigateBack(source = "MyReducer"))
            LCE.Uninitialized
        }
        else -> LCE.Uninitialized
    }
}
```

## Producing LCE

```kotlin
// Loading, then Content per value, then Error if upstream fails.
repository.getSong(id).asLce("loadSong").onEach(::updateSong).launchIn(scope)

// One-shot: Content with the result, or Error.
val result: LCE<Song> = lceOf("loadSong") { repository.fetchSong(id) }

state.listResults.isTerminal() // Content or Error
state.listResults.hasContent() // Content with at least one element
```

Semantics, pinned by the module's tests:

- `asLce` emits `Loading` first, then each value as `Content`. A flow that completes empty emits
  only `Loading`. An upstream failure becomes `Error(operation, cause)` after any earlier values.
- A failure thrown by the collector is not caught (flow exception transparency).
- Cancellation is never reported as `Error`. A `CancellationException` thrown by upstream, or by the
  block given to `lceOf`, is rethrown, as is the caller's own cancellation.
- A `TimeoutCancellationException` from a `withTimeout` *inside* the flow or block is the operation
  timing out while the caller is still active, so it is reported as `Error`. A timeout *around*
  the collection or call cancels the caller and is rethrown.
- `asLce` and `lceOf` report every non-cancellation `Throwable`, including `Error`s such as
  `AssertionError`: a browser's failed connection is an `Error`, not an `Exception`. `asLce` matches
  `Flow.catch`.
- `Loading` is emitted when collection starts, not when the flow is built. A caller that needs
  `Loading` in its state before the collecting coroutine runs sets it itself first.
- `hasContent` applies to `LCE<Collection<*>>`; there is no `Empty` state, an empty collection is
  `Content`.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `kotlin.serialization`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source set:** `commonMain`
- **SAGE/module dependencies:** `:common:coroutines` (api, for `Flow`), `:common:logging`, `kotlinx-serialization-core`
