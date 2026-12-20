# `:common:debug`

> Reactive providers that surface debug-build toggles as `StateFlow`s.

Debug-build tooling that adapts the `Flow<Boolean>` settings from
`:common:settings:general`'s `DebugSettingsManager` into hot `StateFlow`s the UI can
read directly. Each provider seeds an initial value and keeps it in sync with the
stored setting on a background dispatcher.

## Contents

| File | What it is |
| --- | --- |
| `ShowDebugProvider.kt` | Exposes `showDebugFlow: StateFlow<Boolean>` mirroring `DebugSettingsManager.getShouldShowDebug()` — whether debug options should be visible. |
| `RenderOverlayProvider.kt` | Exposes `showRenderOverlayFlow: StateFlow<Boolean>` mirroring `getShouldShowRenderOverlay()` — whether the render/perf overlay should be drawn. |
| `ListItemOverlayProvider.kt` | Exposes `showListItemOverlayFlow: StateFlow<Boolean>` for `DebugSettingsManager.getShouldShowListItemOverlay()` ANDed with `getShouldShowDebug()` — whether the list-item debug overlay should be drawn, cleared while developer options are hidden. |

## Why depend on this module

Depend on `:common:debug` when UI or other always-running components need a snapshot
+ reactive `StateFlow` of a debug toggle rather than collecting the raw settings
`Flow` themselves. Each provider takes a `DebugSettingsManager`, a `CoroutineScope`
in which to keep the mirror running, and `SageDispatchers`; it depends (privately) on
`:common:settings:general`. `ListItemOverlayProvider` ANDs the stored list-item overlay
flag with show-debug, so hiding developer options clears the overlay without changing the
stored preference.

## Using it

```kotlin
val provider = ShowDebugProvider(debugSettingsManager, appScope, dispatchers)

// Read the current value or collect changes:
if (provider.showDebugFlow.value) showDebugMenu()
provider.showDebugFlow.collect { visible -> /* … */ }
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source set:** `commonMain`
- **SAGE/module dependencies:** `:common:coroutines` (`api`), `:common:settings:general` (`implementation`)
- **Tests:** `ListItemOverlayProviderTest` pins the stored overlay AND show-debug rule: hiding
  developer options clears the effective flag while the preference survives.
