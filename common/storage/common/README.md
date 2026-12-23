# `:common:storage:common`

> The `Storage` key/value persistence interface — SAGE's platform-agnostic settings abstraction.

A single `:api`-style interface for reading and writing simple typed values
(strings, ints) by key, with reactive `Flow` reads. It declares the contract;
platform-backed implementations (e.g. DataStore/preferences) live elsewhere and
are wired separately. Exists so common code can persist and observe small bits of
state without depending on any platform storage library.

## Contents

| File | Source set | What it is |
| --- | --- | --- |
| `TypedStorage.kt` | commonMain | Extensions on `Storage` over its string half: `saveBoolean`/`booleanFlow(key, default)` and `saveEnum`/`enumFlow(key, default)`. |
| `Storage.kt` | commonMain | `interface Storage`: `saveString`/`saveInt` writers plus `savedStringFlow(key)` / `savedIntFlow(key)` returning a `Flow<String?>` / `Flow<Int?>` that emits the current value and subsequent updates. |
| `AreaStorage.kt` | commonMain | Backend over a synchronous string area (`StorageArea`), with an optional key prefix and `onExternalChange` for changes made elsewhere. All the browser logic lives here so it is tested on every target. |
| `PropertiesFileStorage.kt` | jvmMain | Desktop backend: a `java.util.Properties` file, written atomically through `:common:atomic-files`. |
| `DataStoreStorage.kt` | androidMain | Android backend over a Preferences `DataStore`, taken as a constructor argument. |
| `LocalStorageStorage.kt` | jsMain | A thin wrapper binding `AreaStorage` to `window.localStorage` and the cross-tab `storage` event. |

## Backends

```kotlin
// Desktop: file and header comment are the caller's; the format is Properties.store.
PropertiesFileStorage(File(dir, "settings.properties"), header = "My app desktop settings")

// Browser: the prefix (default none) is added to every localStorage key.
LocalStorageStorage(keyPrefix = "")

// Android: build the DataStore inside the provider that builds this class (see below).
DataStoreStorage(dataStore, scope, dispatchers, log = hatchet::v)
```

Stored data is a contract, so file name, header, key prefix and DataStore name are all the
caller's. Existing data written by an app's own earlier copy of these classes reads back
unchanged, and the desktop file stays readable by that old code:

- **File.** Lines `string.<key>=<value>` and `int.<key>=<value>` in the encoding `Properties.store`
  writes (ISO-8859-1, `\uXXXX` for other characters, `\:` and `\=` escaped). Other lines and
  non-numeric ints are ignored on load, and are not written back on the next save. The file has the
  ordinary mode the process umask gives (typically 0644).
- **Browser.** A value is the plain text under `keyPrefix + key`; an int is its decimal text.
- **DataStore.** The DataStore's own file, `stringPreferencesKey(key)` / `intPreferencesKey(key)`.

### Constructing the DataStore

Create the DataStore in the same `@Provides` that builds `DataStoreStorage`, as a private
`preferencesDataStore(name = ...)` delegate, and do not expose `DataStore<Preferences>` as a graph
binding of its own: Metro fails on it when the binding is consumed from another module's graph.
`DataStoreStorage` is not a DI binding and needs no graph support.

## The contract

All backends:

- A key that was never saved reads as `null`; a saved value is read back, and a collector that is
  already active sees later saves.
- Keys are independent, may contain `:`, `=`, whitespace, newlines and non-ASCII characters, and
  values survive reopening the same backing data.
- Saves of different keys made at the same time all survive.

Where backends differ, and what each really does (`StorageContractTest` takes these as declared
capabilities and checks them):

| | File (JVM) | Browser | DataStore (Android) |
| --- | --- | --- | --- |
| Save visible in a flow when the call returns | yes | yes | **no**, once the DataStore has written it |
| Same name as string and int | separate slots | **one slot**: `saveInt` also moves the string flow (to the int's text); `saveString` does not move the int flow | **one typed slot**: the later save replaces the other type's value, and the flow of the replaced type throws `ClassCastException` |
| Successive saves of one key land in call order | yes | yes | **not guaranteed** (existing behaviour): each save is its own coroutine on the disk dispatcher, which is multi-threaded in the apps |
| Thread-safe | yes | no (one page thread) | yes |

Do not rely on the rows where they differ; a key should have one type and be read after the
DataStore has had time to write it (collect the flow rather than reading once).

`log` receives one line per save and per read on the DataStore backend, with the value. A save that
fails there (a full disk) is also only logged: the flow keeps the old value and nothing is thrown.

## Typed settings

`Storage` extensions store a boolean or an enum as text, so the data is the same on every backend:

- a boolean is exactly `true` or `false` (lowercase); any other text, or none, reads as the default;
- an enum is its exact `name` (case-sensitive, never the ordinal); any other text, or none, reads as the default.

The key and the default are always parameters, so an app keeps the key its users already have.

```kotlin
val showHints: Flow<Boolean> = storage.booleanFlow("setting.hints", default = true)
fun setMode(mode: Mode) = storage.saveEnum("setting.mode", mode)
val mode: Flow<Mode> = storage.enumFlow("setting.mode", default = Mode.AUTO)
```

## Why depend on this module

Depend on `:common:storage:common` when common/feature code needs to persist or
observe a small piece of user/app state (a setting, a flag, a last-used value)
and must stay multiplatform. You depend on this for the type; the app wires a
concrete `Storage` implementation through DI. It `api`-exposes
`:common:coroutines` so consumers get `Flow` without an extra dependency, and, on
Android only, the DataStore preferences library.

## Using it

```kotlin
class ThemeRepository(private val storage: Storage) {
    val themeName: Flow<String?> = storage.savedStringFlow(KEY_THEME)

    fun setTheme(name: String) = storage.saveString(KEY_THEME, name)

    companion object { private const val KEY_THEME = "theme" }
}
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source sets:** `commonMain`; `jvmMain` (depends on `:common:atomic-files`, not visible to Android or JS); `androidMain` (DataStore preferences); `jsMain`
- **SAGE/module dependencies:** `:common:coroutines` (`api`), `:common:atomic-files` (JVM only)
- **Tests:** `StorageContractTest` (commonTest) is run by each backend. The browser logic runs on JVM, Android host and JS; the file backend on JVM; DataStore on Android host (on a temp file).
