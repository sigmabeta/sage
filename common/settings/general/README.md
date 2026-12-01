# `:common:settings:general`

> Typed accessors over key-value `Storage` for general and debug app settings.

Two thin managers that wrap `:common:storage:common`'s `Storage` to expose named
boolean settings as read/write pairs, plus the `ThemeMode` choice. Reads come back as
`Flow`s (so callers react to changes); writes persist immediately. The managers are built on
`Storage.booleanFlow`/`saveBoolean`, so a boolean is stored as exactly `true` or `false`.

## Contents

| File | What it is |
| --- | --- |
| `GeneralSettingsManager.kt` | App-wide prefs: `getKeepScreenOn`/`setKeepScreenOn` (default `true`) and `getNeedsAutoMigrate`/`setNeedsAutoMigrate` (default `true`). |
| `ThemeMode.kt` | `LIGHT` / `DARK` / `SYSTEM`. `darkOverride` is the nullable flag `ThemedSystemBars.setDarkTheme` takes (true dark, false light, null follows the system); `isDark(systemDark)` resolves it; `fromStorageValue` parses stored text. |
| `DebugSettingsManager.kt` | Debug-build toggles: show-debug-options, use-fake-api, delay-loading-ops, show-snackbars, and show-render-overlay — each a `get…(): Flow<Boolean>` / `set…(value)` pair, all defaulting to `false`. |

## Why depend on this module

Depend on `:common:settings:general` wherever code needs to read or flip these
specific settings. `DebugSettingsManager` in particular is the backing store for the
debug providers in `:common:debug` (which depends on this module). Both managers take
a `Storage`, so the storage layer must be wired below them in the graph.

## Using it

```kotlin
val settings = GeneralSettingsManager(storage)

// Reactively observe a setting:
settings.getKeepScreenOn().collect { keepOn -> /* … */ }

// Persist a new value:
settings.setKeepScreenOn(false)
```

### Theme mode

The storage key is the app's: SAGE fixes none, so each app keeps the key its users already have.
The value is the entry's exact name (`LIGHT`, `DARK`, `SYSTEM`); a missing, unknown or
wrong-case value reads as `SYSTEM`.

```kotlin
val theme: Flow<ThemeMode> = storage.enumFlow(KEY_THEME, ThemeMode.DEFAULT)
fun setTheme(mode: ThemeMode) = storage.saveEnum(KEY_THEME, mode)

themedSystemBars.setDarkTheme(mode.darkOverride)
val dark = mode.isDark(systemDark = isSystemInDarkTheme())
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source set:** `commonMain`
- **SAGE/module dependencies:** `:common:coroutines`, `:common:storage:common`
- **Tests:** `commonTest`: characterisation of the stored keys, text and defaults of both managers, and `ThemeMode`.
