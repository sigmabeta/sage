# `:common:crash`

> Keeps every uncaught exception in a file on the device, and sends it as a `crash` **Event** at the next launch.

A dying process can't be trusted to send anything, so the handler only writes a file, on the crashing
thread. The next launch reads the files and records what is new in the app's **Telemetry**
([`:common:telemetry`](../telemetry/README.md)). The file has the whole exception, messages included, for a
crash-log screen; the Event has only the structural fields. A browser app sends its crashes as they happen
and needs only `:common:telemetry`.

## Contents

| File | What it is |
| --- | --- |
| `CrashReporter.kt`, `CrashReportStore.kt` | The contracts: `install()` the handler; `list()` the reports newest first, and `clear()` them. |
| `CrashReport.kt` | One report, as stored. |
| `CrashTelemetryDrain.kt` | `drain()` sends the crashes of earlier runs. |
| `CrashSource.kt` | Where the drain finds crashes: a list of `DatedCrash`es and the key of the source's own marker. The seam for crashes that don't come from the files. |
| `StoredCrashes.kt` | The `CrashSource` over a `CrashReportStore`; reduces each report with `TelemetryCrashFields`. |
| `FileCrashReporter.kt`, `FileCrashReportStore.kt` | *JVM-family.* The handler that writes `crash-<epoch ms>.json`, and the reader. |
| `CrashBindings.kt` | *JVM-family.* Opt-in Metro container for all of the above, and `CrashDirectory`, which the graph provides. |
| `CrashReportFiles.kt` | *internal.* The file naming. |

## Integrating it

First integrate `:common:telemetry`. Then, on Android, desktop and server:

1. List `CrashBindings` in the graph's `bindingContainers`.
2. Provide a `CrashDirectory`: a directory of the app's own that holds nothing else.
3. At launch, install the handler before anything else, and drain once the reporter has started.

```kotlin
@Provides
fun provideCrashDirectory(context: Context): CrashDirectory = CrashDirectory(context.filesDir.resolve("crashes"))

graph.crashReporter.install()
graph.telemetryReporter.start()
errorForwarder.attach(graph.telemetryReporter.telemetry)
scope.launch(dispatchers.disk) { graph.crashTelemetryDrain.drain() }
```

| | Android | Desktop | Server | Browser |
| --- | --- | --- | --- | --- |
| Directory | `filesDir/crashes` | `<app data>/crashes` | `<data dir>/crashes`, kept across restarts | none |
| Start it in | `Application.onCreate` | `main` | `main` | see [Browser crashes](../telemetry/README.md#browser-crashes) |

- **Server and desktop.** An uncaught exception on a thread other than `main` doesn't end a JVM. Its
  report is written at once but sent at the next start.
- **Server.** Its `Storage` must outlive a restart too. With a new one each start, every drain is the
  first drain and nothing is ever sent.
- **Another source.** Contribute a `CrashSource` to the graph's set (`@Provides @IntoSet`) with a marker
  key of its own.

## Rules to know

- **What is sent:** `exception_class`, `thread`, `stack` and `recent_errors` (the tags of the last errors
  logged), with the crash's own time. No exception message, no logged text and no message inside a stack.
- **The first drain sends nothing.** It sets the marker (`telemetry.crash.reported_through_ms`), so crashes
  from before the app had Telemetry stay on the device.
- **With consent off** the marker still moves, so a crash from that time is never sent later.
- **At most once.** A crash is recorded only after storage holds the new marker. If the marker can't be
  saved, the crash waits for the next launch. If the app dies between the saved marker and the reporter
  writing the Event to its queue, that crash is not sent; its file is still there.
- **The handler never replaces the platform's own.** The handler installed before it always runs after it,
  even if the report or the logger fails. With none installed it prints the exception, as the JVM would have.
- **A logger used here must not block in `recentErrors`.** The handler reads it on the crashing thread.
  SAGE's loggers read it without a lock.
- **The files belong to the crash-log screen.** The drain never changes or deletes one; the reporter keeps
  the newest 20.
- **The file format and the marker key are fixed.** Installed apps already have them. The tests pin both.

What a minified Android app sends for `exception_class` and `stack` is described in
[Class names in a minified app](../telemetry/README.md#class-names-in-a-minified-app).

## Module facts

- **Plugins:** `sage.kmp`, `sage.kmp.js`, `kotlin.serialization`, Metro
- **Targets:** Android + JVM; JS when built with `-Psage.js`, for a shared crash-log screen (the contracts
  and the drain only)
- **Source sets:** `commonMain`; `jvmSharedMain` (`src/main/java`) for the handler and the files
- **SAGE dependencies:** `:common:telemetry` (`api`, in public signatures); `:common:atomic-files` and
  `:common:di` in `jvmSharedMain`
- **Tests:** `commonTest` pins the drain; `src/test/java` pins the handler, the stored format against a
  literal report, and the whole encoded `crash` record from a thrown exception to the request. Run them with
  `./gradlew :common:crash:check`, and with `-Psage.js=true :common:crash:jsTest` for JS.
- **Split:** the contracts and the implementation share this module, for the reason `:common:telemetry` is
  one module (ADR 0001): what a crash may say must not vary by app.
