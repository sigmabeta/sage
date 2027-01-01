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
| `assertStringTableCovers(provider, ids, allowEmpty)` | Asserts that `provider` resolves every id in `ids` to non-blank text. Collects every uncovered id (blank text or a provider exception) into one failure naming the ids; `allowEmpty = true` permits empty or whitespace-only text as intentional copy. |
| `assertLaunchBackgroundMatches(resourceDirectory, lightBackground, darkBackground)` | Android and JVM only. Asserts that an app's `sage_launch_background` resources equal its light and dark `ColorScheme.background`. See below. |
| `FakeAnalytics()` | No-argument analytics that does nothing but record: `actions`, `screenViews`, `events`, `errors`, `autoRefreshCount`. Open, so a test can extend it. |
| `FakeTelemetry(isReporting)` | Records every `Telemetry` call, in order, in `calls` (`AppOpen`, `ScreenView`, `Error`, `Crash`, `Search`, `Action`, and `Recorded` for an app's own Event); `screenViews` lists the destinations and `crashes` the crashes. It applies no consent and no de-duplication. `recordError` and `recordCrash` return `isReporting`, true by default; pass false for a silent build's. |
| `FakeTelemetryConsent(initial, loaded)` | A `TelemetryConsent`, on and already loaded by default. With `loaded = false` it reads as off and emits nothing until `finishLoading()`. `stored` is what a real store would hold; `setEnabledCalls` keeps every write. |
| `FakeStorage(initial, keySharing, saveVisibility, interleaveReads)` | In-memory `Storage` that models the storage contract (see below). Switches: `failWrites`, `failReads`, `failIntReads`, `readFailure`, `intReadFailure`. `writeExternally(key, value)` simulates another writer; `raw(key)` reads the stored text; `pendingSaves` and `flushSaves()` / `flushSave(i)` / `flushSaves(order)` drive deferred saves. |
| `FakeLibraryFolderSource(initial, walk)` | In-memory `LibraryFolderSource`. Adds and removes change `locations` and are kept in `addedLocations` and `removedLocations`; `setLocations` replaces the list without recording. `walk` is what a walk replays. |
| `FakeLibraryScanner(initial)` | A `LibraryScanner` that scans nothing. `pushStatus` and `pushEvent` move it; `startCount` and `clearCount` count the calls, and `clearScan` goes back to idle. A late collector hears the latest scan's events so far. |
| `TestCollector()` | Android and JVM only. A Telemetry collector on the loopback address, for testing a whole app graph: `endpoint` for the graph, `bodies` received, `await(texts, queue, timeout)` and `awaitQueueEmpty(queue, timeout)`. See below. |
| `RecordingHatchet(recentErrors)` | Keeps `entries` (severity + message), `errors`, `formatted` (`"e: text"`), `messagesAt(severity)`; errors also feed `recentErrors` through `RecentErrors`. |
| `SageDispatchers.single(dispatcher)` | All four dispatchers are one dispatcher (default `UnconfinedTestDispatcher`). |
| `setUpMainDispatcher()` / `tearDownMainDispatcher()` / `withMainDispatcher { }` | Plain functions that point `Dispatchers.Main` at a test dispatcher and restore it. Call them from any framework's set-up and tear-down. |
| `setUpSkiko()` | Android and JVM only. Lets a test draw with Compose, or make an `ImageBitmap`, without a window or a test scene on the desktop; does nothing on Android. Call it from the set-up. The test's module brings Compose UI itself. |
| `Flow<LCE<T>>.awaitContent()` / `awaitError()` / `awaitLoading()` | Wait for one state. `awaitContent` fails at once, naming the operation and cause, when an error arrives first. |

## String-table coverage

An app's string table test should pin that every id its screens and the shared renderers can emit
has text. Use the shared assertion instead of looping over ids yourself:

```kotlin
assertStringTableCovers(
    MyStringProvider,
    MyStringId.entries + SageComponentStringId.entries + SageSettingsStringId.entries,
)
```

It fails in one assertion naming every uncovered id; `allowEmpty = true` allows intentionally empty
strings. Formatting of arguments is separate and belongs in the app's own tests.

## Launch background

An Android app declares `sage_launch_background` in `values` and `values-night` for
[SAGE's launch theme](../../android/ui/themes/README.md#setting-up-an-app). The system reads it before any of the app's
code runs, so it repeats the theme's colours. A host test in the application module keeps the two from drifting:

```kotlin
@Test
fun theLaunchBackgroundIsTheThemes() = assertLaunchBackgroundMatches(
    resourceDirectory = File("src/main/res"),
    lightBackground = AppLightColors.background.toArgb(),
    darkBackground = AppDarkColors.background.toArgb(),
)
```

It fails on a colour that differs and on one that is missing, naming the folder and the colour the theme has. The
values must be literal colours (`#RRGGBB`); it doesn't follow references. This module has no Compose dependency, so the
colours are ARGB ints.

## `FakeStorage` and the storage contract

The fake models the contract in `:common:storage:common`'s README, not a contract of its own. Flows
are always live and never complete.

- `keySharing`, how a string key and an int key with one name relate:
  - `SEPARATE`: two slots (the file backend).
  - `SAVE_INT_MOVES_STRING_FLOW` (default): one text slot. `saveInt` also moves the string flow;
    `saveString` does not move the int flow (the browser backend).
  - `ONE_TYPED_SLOT`: the later save replaces the other type's value, and collecting a flow of the
    replaced type throws `ClassCastException` (the DataStore backend).
- `saveVisibility`:
  - `IMMEDIATE` (default): a save is visible in a flow when the call returns.
  - `DEFERRED`: saves queue (`pendingSaves`) and land on `flushSaves()`, in call order. Use
    `flushSave(index)` for one, or `flushSaves(order = listOf(1, 0))` to land them in a chosen
    order, since DataStore may land same-key saves out of order. Unlisted saves stay pending.
- `failWrites` throws at the save call. Under `DEFERRED` the failed save is not queued; a save
  accepted before `failWrites` was set still lands on flush.
- `failReads` and `readFailure` affect string flows only, as the original test fake did. `failIntReads`
  and `intReadFailure` are the int-flow switches.
- `interleaveReads`: a string flow reads the value, yields once, then emits it and carries on live,
  to reproduce a lost update between two read-modify-write callers. It only interleaves on a
  dispatcher whose `yield` really suspends (a standard test dispatcher, not an unconfined one).
- `writeExternally` lands at once, ignores `failWrites` and `DEFERRED`, and under the browser
  relation wakes the int flow too.

The module's tests run the contract's cases for each relation against the fake and against the real
backend with the same relation (browser, file, DataStore), so the fake cannot drift from them
unnoticed.

## Testing what an app graph sends

`TestCollector` receives real HTTP requests, so the graph under test keeps its own engine, dispatchers and queue file. It
runs in real time: don't use `runTest`. A launch's first flush keeps sending until the queue is empty, so an Event
recorded while it is still going can go out in it. On a collector's first launch, after `app_open` has arrived and with
no network-status change, `collector.awaitQueueEmpty(queue)` waits for that flush to finish so an Event recorded after it
stays queued; `await("app_open")` may be satisfied by an earlier launch's body. End the launch once the Event is queued
and start a second one over the same files:

```kotlin
private val collector = TestCollector() // and collector.close() in the tear-down

@Test
fun theGraphSendsItsErrors() {
    val queue = File(directory, "telemetry/queue.jsonl")
    launched(graph(collector.endpoint)) {
        collector.await("app_open")
        collector.awaitQueueEmpty(queue)
        hatchet.e("Private text")
        collector.await("\"error\"", queue = queue)
    }
    val sent = launched(graph(collector.endpoint)) { collector.await("\"error\"") }
    assertFalse("Private text" in sent)
}
```

`launched` is the test's own: it runs the app's launch code, then the block, then cancels the graph's scope and restores
`Thread.getDefaultUncaughtExceptionHandler()`, which installing the crash reporter replaces. For a graph that must send
nothing, wait about a second and check that `bodies` is empty.

## Time in the await helpers

The timeout (default 10 s) is measured by the coroutine's own clock. In `runTest` that is virtual
time, so a timeout costs no real time. Outside `runTest` it is real time, so use the helpers there
only with a dispatcher you control.

`TestCollector.await` and `TestCollector.awaitQueueEmpty` are the exception: always real time, 30 s by default.

`BluntHatchet` (in `:common:logging`) already covers a Hatchet that does nothing.
