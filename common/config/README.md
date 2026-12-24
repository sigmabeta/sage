# `:common:config`

> The mechanics of a TOML config loader for a CLI or a long-running service: read the file, read typed keys,
> refuse keys nothing reads, read the environment, expand `~`, parse durations and clock times.

A plain-JVM, host-only module. The app keeps its own schema: its config type, its defaults, which environment
variables map to which setting, and its validation. This module supplies the parts every such loader repeats.

## Why depend on it

A loader that silently ignores a mistyped key, or a file it cannot parse, reads as applied when it is not. The
helpers here make the strict behaviour the easy one: a missing file is the normal first run, but an unreadable or
malformed file, an unknown key and a value of the wrong type are each a `ConfigException` naming the file and the
key.

## Using it

The usual precedence is defaults, then the file, then the environment, then a command-line override:

```kotlin
fun load(path: String?, home: String, env: (String) -> String?, socketOverride: String?): MyConfig {
    val host = AppDirHost(osName = "", userHome = home, env = env, property = { null })
    val file = expandPath(path ?: TomlConfig.defaultConfigPath("my-app", host = host), home)

    var config = MyConfig.defaults(home, socket = runtimeSocketPath("my-app.sock", "$home/.local/state/my-app", env))
    TomlConfig.keys(file)?.let { keys ->
        keys.string("socket")?.let { config = config.copy(socket = it) }
        keys.string("schedule.at")?.let { config = config.copy(at = it) }   // `at` in [schedule]
        keys.strings("tags")?.let { config = config.copy(tags = it) }
        keys.rejectUnknown()                                               // after every read
    }
    val vars = ConfigEnv(env)
    vars.string("MY_APP_SOCKET")?.let { config = config.copy(socket = it) }
    vars.boolean("MY_APP_SCHEDULE")?.let { config = config.copy(schedule = it) }
    socketOverride?.let { config = config.copy(socket = it) }

    checkSocketPath(config.socket)
    return config.copy(socket = expandPath(config.socket, home))
}
```

## Contents

| File | What it is |
| --- | --- |
| `TomlConfig.kt` | `defaultConfigPath(xdgName, fileName, host)`, `readFile(path)` (null when missing), `parse(filePath, data)`, `keys(path)` |
| `ConfigKeys.kt` | Typed reads (`string`, `long`, `double`, `boolean`, `strings`, `tables`) by dotted key, recorded so `rejectUnknown()` can refuse the rest |
| `ConfigEnv.kt` | Environment reads over a lookup function: `raw`, `string` (empty is unset), `boolean`, `long`; first set name wins |
| `Paths.kt` | `expandPath(path, home)` (leading `~` only) and `expandPathList(list, home, separator)` |
| `Durations.kt` | `parseDuration` (Go-style `1m30s`, a unit required) and `parseClock` (`HH:MM` since midnight) |
| `SocketPaths.kt` | `SOCKET_PATH_LIMIT` (102 bytes, the longest Java can bind on macOS and Linux), `checkSocketPath`, `runtimeSocketPath` (`$XDG_RUNTIME_DIR` first) |
| `ConfigException.kt` | The one error type; its message is the user-facing diagnostic |

## Rules worth knowing

- **Unknown keys.** `rejectUnknown()` walks the whole document, nested tables included, and lists every key no
  read asked for, sorted, in one message. A table counts as known when a read went through it (`schedule.at` makes
  `[schedule]` known). A key that is a top-level setting but sits inside a table, because it was appended after a
  `[table]` header, gets `"schedule.socket" is a top-level setting, not a key of [schedule]` instead of the plain
  `unknown setting "…"`.
- **Arrays of tables.** `tables(key)` reads a `[[section]]` array (or a dotted key such as `a.b` for `[[a.b]]`)
  and returns null when absent, else one `ConfigKeys` per entry in file order; an empty array is an empty list.
  Each entry reads entry-local keys and records them separately. The parent's `rejectUnknown()` accepts the
  section only when `tables(key)` was called and refuses keys nobody read inside any entry as
  `[section] entry <n>: unknown setting "…"` (1-based entry). A value under `key` that is not an array of tables,
  or an array element that is not a table, is a `ConfigException` naming the file and `key`. A `[[section]]`
  nobody asked for is refused like any other unknown setting.
- **Default path.** `defaultConfigPath` uses `:common:app-dirs` with the `Xdg` layout on every OS, so it is
  `<home>/.config/<name>/config.toml` unless `$XDG_CONFIG_HOME` holds an absolute path.
- **Booleans.** `ConfigEnv.boolean` accepts `1 t T true TRUE True` and `0 f F false FALSE False`; anything else is
  null, so the caller keeps its value.
- **Durations.** Every number needs a unit (`ns`, `us`/`µs`/`μs`, `ms`, `s`, `m`, `h`), fractions allowed, one
  leading sign. A bare number, `0` included, is refused.
- **Socket paths.** `SOCKET_PATH_LIMIT` is 102 UTF-8 bytes: Java on macOS refuses 103 or more, where Linux allows
  longer, so 102 is the longest path bindable on both.

## Module facts

- **Plugin:** `sage.jvm`, with the Android API check off (host-only)
- **Targets:** JVM
- **Source sets:** `main`, `test`
- **Dependencies:** `tomlj` (`api`: `ConfigKeys` wraps its table) with `checker-qual` compile-only (tomlj's
  annotations), and `:common:app-dirs` (`api`: `defaultConfigPath` takes its `AppDirHost`); tests use JUnit 4
- **Tests:** typed and nested reads, read recording, unknown-key wording and order (nested, tables, the
  top-level hint), type errors, list shape, arrays of tables (valid entries in order, absent and empty, unknown
  key in a later entry, wrong-typed value in an entry, wrong-typed section, mixed array, dotted nested key,
  unrequested section), missing/unreadable/malformed files, the default path with and without
  `XDG_CONFIG_HOME`, `~` expansion, durations, clock times, the socket limit and a real bind at exactly that limit,
  `XDG_RUNTIME_DIR`, environment reads
