# `:common:settings:general`

> Typed accessors over key-value `Storage` for general and debug app settings.

Two thin managers that wrap `:common:storage:common`'s `Storage` to expose named
boolean settings as read/write pairs, plus the `ThemeMode` choice. Reads come back as
`Flow`s (so callers react to changes); writes persist immediately. The managers are built on
`Storage.booleanFlow`/`saveBoolean`, so a boolean is stored as exactly `true` or `false`.

## Contents

| File | What it is |
| --- | --- |
| `GeneralSettingsManager.kt` | App-wide prefs: `getKeepScreenOn`/`setKeepScreenOn` (default `true`), `getNeedsAutoMigrate`/`setNeedsAutoMigrate` (default `true`), and `getThemeMode`/`setThemeMode` under `setting.general.theme` (default `ThemeMode.DEFAULT`). |
| `GeneralSettingsMigration.kt` | `migratedGeneralSettingsManager(storage, legacyThemeKey)`: a `GeneralSettingsManager` whose `Storage` wrapper copies the app's old theme key to `setting.general.theme` on first read. The new key always wins, an invalid old value is ignored, and the old key stays. |
| `ThemeMode.kt` | `LIGHT` / `DARK` / `SYSTEM`. `darkOverride` is the nullable flag `ThemedSystemBars.setDarkTheme` takes (true dark, false light, null follows the system); `isDark(systemDark)` resolves it. |
| `DebugSettingsManager.kt` | Debug-build toggles: show-debug-options, use-fake-api, delay-loading-ops, show-snackbars, show-render-overlay, and list-item-overlay under `setting.debug.listitem.overlay` — each a `get…(): Flow<Boolean>` / `set…(value)` pair, all defaulting to `false`. |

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

`GeneralSettingsManager` owns the shared theme mode under `setting.general.theme`, read with
`getThemeMode()` and written with `setThemeMode()`. The value is the entry's exact name
(`LIGHT`, `DARK`, `SYSTEM`); a missing, unknown or wrong-case value reads as `ThemeMode.DEFAULT`
(`SYSTEM`).

An app migrating from its own theme key uses `migratedGeneralSettingsManager(storage, legacyThemeKey)`.
The returned manager wraps `storage` so the first read of the theme copies the old key's value
into `setting.general.theme` when the new key is unset; the copy runs lazily on the collector's
dispatcher and does not block. A value already on the new key always wins (an invalid or blank
one included); an old value that is not an exact `ThemeMode` entry name is ignored; the old key
is left in place. The old key is the only thing that varies between apps, and its stored value
must be `ThemeMode`'s entry name.

```kotlin
val settings = migratedGeneralSettingsManager(storage, legacyThemeKey = "setting.theme.mode")

val theme: Flow<ThemeMode> = settings.getThemeMode()
settings.setThemeMode(ThemeMode.DARK)

themedSystemBars.setDarkTheme(mode.darkOverride)
val dark = mode.isDark(systemDark = isSystemInDarkTheme())
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source set:** `commonMain`
- **SAGE/module dependencies:** `:common:coroutines`, `:common:storage:common`
- **Tests:** `commonTest`: characterisation of the stored keys, text and defaults of both managers, `ThemeMode`, and the theme migration (missing keys, copy of each mode leaving the old key, new key precedence including an invalid new value, ignored invalid old values, writing the new key stops migration, the legacy key parameter, and other settings passing through).
