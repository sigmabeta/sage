# `:common:app-dirs`

> Where a desktop or CLI app keeps its data and its configuration, per OS.

A plain-JVM module with no dependencies. Resolving a directory never creates, moves or
reads it; the caller decides when to `mkdirs`.

## Using it

```kotlin
val data = appDataDir(xdgName = "my-app", nativeName = "My App", overrideProperty = "my-app.dir")
val config = appConfigDir(xdgName = "my-app", nativeName = "My App")
```

`overrideProperty` names a system property. When it holds a non-blank value, that value is the
directory itself (taken as given, so a relative path stays relative) and wins over everything else.

## Layouts

`layout` picks where the directory sits; `xdgName` and `nativeName` are the leaf names.

| Layout | Windows | macOS | Linux and others |
| --- | --- | --- | --- |
| `PerOs` (default), data | `%LOCALAPPDATA%`, else `%APPDATA%`, else `<home>/AppData/Local`, then `nativeName` | `<home>/Library/Application Support/<nativeName>` | `$XDG_DATA_HOME/<xdgName>`, else `<home>/.local/share/<xdgName>` |
| `PerOs`, config | `%APPDATA%`, else `%LOCALAPPDATA%`, else `<home>/AppData/Roaming`, then `nativeName` | same as data | `$XDG_CONFIG_HOME/<xdgName>`, else `<home>/.config/<xdgName>` |
| `Xdg` | the Linux column | the Linux column | the Linux column |
| `HomeDot` | `<home>/<xdgName>` | `<home>/<xdgName>` | `<home>/<xdgName>` (data and config are the same directory) |

A variable that is unset, empty or blank is ignored. An XDG variable that is not an absolute path
is ignored too, as the XDG specification requires. The Windows variables are not checked for being
absolute.

**Keeping an existing path.** An app that already writes somewhere keeps that place by picking the
layout that reproduces it: `Xdg` for an app that used XDG paths on every OS, `HomeDot` (with the
full dot name as `xdgName`) for one that used `~/.name` everywhere. For any other path, the app
passes the directory itself and skips this module.

## Testing

`AppDirHost` carries the OS name, home directory, environment lookup and property lookup.
`AppDirHost.system()` reads the running JVM; a test builds its own, so no case reads the real machine.

## Module facts

- **Plugin:** `sage.jvm`
- **Targets:** JVM only, so desktop, CLI and server code can use it directly; a KMP module depends on it from
  its JVM source set
- **Source sets:** `main`, `test`
- **Dependencies:** none (leaf); tests use JUnit 4
