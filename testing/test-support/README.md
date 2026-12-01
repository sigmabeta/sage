# `:testing:test-support`

> Fakes of SAGE interfaces for unit tests.

Multiplatform (`sage.kmp` + `sage.kmp.js`). Every dependency has a JS target, so it works in
`commonTest` of a module that also builds for the browser. It has no JUnit dependency.

**Add it to test source sets only.** It depends on `kotlinx-coroutines-test` and fakes that
have no place in a shipped app:

```kotlin
named("commonTest") { // or jvmTest / jvmSharedTest
    dependencies { implementation(libs.sage.testing.testSupport) }
}
```

Package: `net.sigmabeta.sage.testing`.

## Contents

| API | What it is |
| --- | --- |
| `FakeStringProvider.ids()` | Returns the id's `toString()`, whatever the arguments. |
| `FakeStringProvider.prefixed(prefix, separator, joiner)` | `prefix + id`, then `separator` and the arguments joined with `joiner` (defaults give `str-ID:a:b`). |
| `FakeStringProvider.throwing()` | Every call fails with the id named, for scenarios that must not ask for a string. |
| `FakeAnalytics()` | No-argument analytics that does nothing but record: `actions`, `screenViews`, `events`, `errors`, `autoRefreshCount`. Open, so a test can extend it. |
| `FakeStorage(initial, sharedKeys, saveVisibility, interleaveReads)` | In-memory `Storage` with switches `failWrites`, `failReads`, `readFailure`; `writeExternally(key, value)` simulates another writer; `raw(key)` reads the stored string. |
| `RecordingHatchet(recentErrors)` | Keeps `entries` (severity + message), `errors`, `formatted` (`"e: text"`), `messagesAt(severity)`; errors also feed `recentErrors` through `RecentErrors`. |
| `SageDispatchers.single(dispatcher)` | All four dispatchers are one dispatcher (default `UnconfinedTestDispatcher`). |
| `setUpMainDispatcher()` / `tearDownMainDispatcher()` / `withMainDispatcher { }` | Plain functions that point `Dispatchers.Main` at a test dispatcher and restore it. Call them from any framework's set-up and tear-down. |
| `Flow<LCE<T>>.awaitContent()` / `awaitError()` / `awaitLoading()` | Wait for one state. `awaitContent` fails at once, naming the operation and cause, when an error arrives first. |

## Choices on `FakeStorage`

- `sharedKeys = true` (default): one key holds one value. An int saved under a key reads as a string
  and a numeric string reads as an int; live flows of the other type update too. `false`: strings and
  ints are separate namespaces, so the same key can hold one of each.
- `saveVisibility = LIVE` (default): a save is emitted to flows already being collected.
  `SNAPSHOT`: each collection emits the value at the moment it starts and completes, so a save is
  seen only by later collections.
- `interleaveReads = true`: a string flow reads the value, yields once, then emits it, to reproduce a
  lost update between two read-modify-write callers.

## Time in the await helpers

The timeout (default 10 s) is measured by the coroutine's own clock. In `runTest` that is virtual
time, so a timeout costs no real time. Outside `runTest` it is real time, so use the helpers there
only with a dispatcher you control.

`BluntHatchet` (in `:common:logging`) already covers a Hatchet that does nothing.
