# `:common:crash`

> Keeps every uncaught exception in a file on the device, and sends it as a `crash` **Event** at the next launch.

A dying process can't be trusted to send anything, so the handler only writes a file, on the crashing
thread. The next launch reads the files and records what is new in the app's **Telemetry**
([`:common:telemetry`](../telemetry/README.md)). The file has the whole exception, messages included, for a
crash-log screen; the Event has only the structural fields. A browser app sends its crashes as they happen
and needs only `:common:telemetry`.

On Android 11 and later an app can also send its native crashes and ANRs. Android records those itself, and the
next launch reads the records. They are in no file here, so a crash-log screen doesn't show them.

## Contents

| File | What it is |
| --- | --- |
| `CrashReporter.kt`, `CrashReportStore.kt` | The contracts: `install()` the handler; `list()` the reports newest first, and `clear()` them. |
| `CrashReport.kt` | One report, as stored: everything the exception says, and `structuralStack`, the part that may be sent. |
| `CrashTelemetryDrain.kt` | `run()` sends the crashes of earlier runs, then follows the consent. In a build that doesn't report it only clears the markers. |
| `CrashSource.kt` | Where the drain finds crashes: a list of `DatedCrash`es, each read only when it is about to be sent, and the key of the source's own marker. The seam for crashes that don't come from the files. |
| `StoredCrashes.kt` | The `CrashSource` over a `CrashReportStore`; reduces each report with `TelemetryCrashFields`. |
| `FileCrashReporter.kt`, `FileCrashReportStore.kt` | *JVM-family.* The handler that writes `crash-<epoch ms>.json`, and the reader. |
| `CrashBindings.kt` | *JVM-family.* Opt-in Metro container for all of the above, and `CrashDirectory`, which the graph provides. |
| `ExitInfoCrashes.kt` | *Android.* The `CrashSource` over Android's own exit records: native crashes and ANRs. |
| `ExitInfoCrashBindings.kt` | *Android.* Opt-in Metro container that adds it to the drain's sources. |
| `ProcessExit.kt` | *internal, Android.* What is read of an `ApplicationExitInfo`, and the only code that touches one. |
| `Tombstone.kt`, `ProtoReader.kt`, `AnrTrace.kt`, `NativeFrame.kt`, `NativeThreadName.kt` | *internal, Android.* The two kinds of trace, reduced to the signal, a thread name and frames; the formats' AOSP revisions are named there. |
| `CrashReportFiles.kt`, `StructuralStack.kt` | *internal, JVM-family.* The file naming; an exception's types and frames, taken from the exception and not from its printed text. |

## Integrating it

First [integrate `:common:telemetry`](../telemetry/README.md#integrating-it). Then, on Android, desktop and server:

1. List `CrashBindings` in the graph's `bindingContainers`.
2. Provide a `CrashDirectory`: a directory of the app's own that holds nothing else.
3. At launch, install the handler before anything else, and run the drain once the reporter has started.
   It goes on until its scope is cancelled, so launch it in the app's.

```kotlin
@Provides
fun provideCrashDirectory(context: Context): CrashDirectory =
    CrashDirectory(context.noBackupFilesDir.resolve("crashes"))

graph.crashReporter.install()
graph.telemetryReporter.start()
graph.errorForwarder.attach(graph.telemetryReporter.telemetry)
graph.scope.launch(graph.dispatchers.disk) { graph.crashTelemetryDrain.run() }
```

| | Android | Desktop | Server | Browser |
| --- | --- | --- | --- | --- |
| Directory | `noBackupFilesDir/crashes` | `<app data>/crashes` | `<data dir>/crashes`, kept across restarts | none |
| Start it in | `Application.onCreate` | `main` | `main` | see [Browser](../telemetry/README.md#browser) |

- **Android: `noBackupFilesDir`, not `filesDir`.** By default Android backs up `filesDir` and copies it to a new device, and
  these files have whole exception messages, which must not leave the device. An app that already keeps them in
  `filesDir` must move or delete the old `crashes` folder when it changes, before it installs the handler: files left there are
  still backed up. Moving keeps the crash-log screen's reports and any crash not sent yet.
- **Server and desktop.** An uncaught exception on a thread other than `main` doesn't end a JVM. Its
  report is written at once but sent at the next start.
- **Server.** Its `Storage` must outlive a restart too. With a new one each start, every launch is the
  first and nothing is ever sent.
- **Android.** For native crashes and ANRs, list `ExitInfoCrashBindings` too; see
  [Native crashes and ANRs](#native-crashes-and-anrs).
- **Another source.** Contribute a `CrashSource` to the graph's set (`@Provides @IntoSet`) with a marker
  key of its own.

## Native crashes and ANRs

An Android graph that lists `CrashBindings` adds one container. It needs the `Context` the graph already provides:

```kotlin
bindingContainers = [TelemetryBindings::class, /* … */ CrashBindings::class, ExitInfoCrashBindings::class]
```

| Android | API | Native crash | ANR |
| --- | --- | --- | --- |
| 8 to 10 | 26–29 | not sent | not sent |
| 11 | 30 | sent as `NativeCrash`, without thread or stack | sent, with its stack |
| 12 and later | 31+ | sent, with its stack | sent, with its stack |

Either can also come without a stack, because Android keeps only a few traces for all apps together.

| Field | Native crash | ANR |
| --- | --- | --- |
| `exception_class` | the signal, such as `SIGSEGV`; `NativeCrash` if unknown | `ANR` |
| `thread` | the crashing thread's name, or `unknown` (see below) | `main` |
| `stack` | the crashing thread's native frames | the main thread's native and Java frames |
| `recent_errors` | empty: the dead process's list is gone | empty |

A native frame looks like `#00 pc 000000000004f3a8  libc.so (abort+180)`: the address in the library, its file
name, the function if known, and the offset in it.

- **Never sent, and never read:** the exit's description, the abort message, registers, memory, log lines, open
  files, the command line, an ANR's reason and locks, and every other thread.
- **A part that isn't clearly a library or a function is left out**, and a frame with neither is not sent. A
  library is a file in a directory only the system or the installer writes to, or one named `lib….so`; its
  directory is never sent. A function is sent by its qualified name, without parameter and template types. One word
  is a valid name, so don't build function names from the user's text.
- **An app's own thread names never appear in a native crash.** Android has only 15 characters of the name, often its
  last 15, so a piece of a server's address or of a file's path can look like a name. Only `main` and a few names every app
  has are sent, such as `RenderThread`, `DefaultDispatch` and `AsyncTask #1`; every OkHttp thread is `OkHttp`, and any other
  is `unknown`. The frames say which code it ran.
- **A Java frame needs a class, a method and a source file** as compilers name them. An ANR trace that seems to have two
  main threads, or one outside the list of threads, has no stack: a window's title comes first in the trace and could
  be made to look like one. A title that fakes the list too, in a trace that has lost the real one, can't be told.
- **Only an ANR that ended the process is recorded.** One the user waits out is not sent.
- **Their own marker**, `telemetry.exit_info.reported_through_ms`. An app that adds this later sends none of the crashes
  from before. The rules below hold for these crashes too.
- **All processes of the app count**: the one named after the package and those named `<package>:…`. Any other
  process, such as a WebView's renderer or one with a name of its own in the manifest, is left out. The Event
  doesn't say which process it was. Run the drain in one process only: two would each send every crash.
- **An update keeps the records**, so a crash of the old version can be sent by the new one, and the Event then
  names the new version. Uninstalling the app removes them. Clearing its data doesn't, but it removes the marker,
  so the next launch counts as the first and sends none of them.
- **An exception's crash is recorded by Android too**, but skipped here: the crash files have it.

## Rules to know

- **What is sent of an exception:** `exception_class`, `thread`, `stack` and `recent_errors` (the tags of the last errors
  logged), with the crash's own time. No exception message, no logged text and no message inside a stack.
- **The stack is built from the exception**, never from its printed text: a message can hold a line that looks
  like a frame or a cause. A file from before `structuralStack` has only the text, so less of it is sent: the
  exception's type and the lines shaped like a frame of named code. The types of its causes and suppressed
  exceptions are lost, and so are frames with unusual names. A perfect stack frame in a cause's message can't
  be told from a real one there, nor can one in the exception's own message if its `toString()` or
  `getLocalizedMessage()` is overridden.
- **If the stack can't be built, none is sent.** The report is still written, with an empty `structuralStack`, so the
  printed text is never used for it.
- **The first launch sends nothing.** It sets the marker (`telemetry.crash.reported_through_ms`), so crashes
  from before the app had Telemetry stay on the device.
- **A build that doesn't report still writes crash files, and Android still records its exits.** It can share both,
  and its storage, with a Reporting build: a dev build, a malformed version, a build with no endpoint, or a One-off
  Build that a Nightly replaces. Those crashes aren't the Reporting build's, so the silent build's drain clears every source's marker, and
  the next Reporting launch counts as the first. So run the drain in every build. Three consequences:
  - a real crash of the Reporting build that it had not sent yet is lost;
  - a silent run that ends before its drain has cleared the markers leaves them as they were. If it crashed, the next
    Reporting launch sends that crash as its own.
  - on desktop, a silent build and a Reporting build that are open at the same time on one data directory undo each other's
    work: the Reporting one can save a marker after the silent one cleared it, or write the old one back, since each save
    writes all the settings it has in memory. If the silent build crashes later, the next Reporting launch sends that crash as
    its own. To avoid it, give the development run a data directory of its own.
- **A crash with consent off is not sent.** The marker moves to the current time when a launch finds consent off
  and whenever consent is turned on. If storage refuses, that is tried again every minute until it works or
  the app ends. A crash from earlier in the same run that was not sent yet goes with it. Two gaps remain,
  where a later launch that finds consent on would send such a crash:
  - the app ended after consent was turned on and before the marker was saved;
  - consent was switched off and on so fast that `TelemetryConsent.enabled` never reported the "off".
- **Call `run()` once per launch.** A second call on the same drain does nothing but log a warning.
- **Only crashes from before the launch read the consent are sent.** A later one, in a process that lives on,
  waits for the next launch.
- **At most once.** A crash is recorded only after storage holds the new marker. So some are not sent at all,
  though their files are still there:
  - the app died between the saved marker and the reporter writing the Event to its queue;
  - it couldn't be read. It is not tried again;
  - the marker was saved, but took longer than 5 seconds. If it was never saved, a later launch sends the crash;
  - the file was written after the drain had listed the files, with an earlier time than one of those.
- **Clock changes.** A crash stamped later than now is never sent; its time is kept under
  `telemetry.crash.reported_through_ms.skipped`. If the marker itself is later than now, it goes back to now,
  that launch sends nothing, and the crashes it no longer covers are kept there too.
- **The handler never replaces the platform's own.** The handler installed before it always runs after it,
  even if the report, the logger or memory fails. With none installed it prints the exception, as the JVM would have.
- **A logger used here must not block in `recentErrors`.** The handler reads it on the crashing thread.
  SAGE's loggers read it without a lock.
- **The files belong to the crash-log screen.** The drain never changes or deletes one; the reporter keeps
  the newest 20. Those dated in the future go first, and the one just written always stays. So after crashes
  with the clock set far in the past, the real reports count as dated in the future and go first.
- **The time names the file.** A second crash in one millisecond is stamped with the next free one.
- **The file format and the marker key are fixed.** Installed apps already have them, and an older build must
  still read a newer file: only add fields, with a default. The tests pin both.

What a minified Android app sends for `exception_class` and `stack` is described in
[Class names in a minified app](../telemetry/README.md#class-names-in-a-minified-app).

## Module facts

- **Plugins:** `sage.kmp`, `sage.kmp.js`, `kotlin.serialization`, Metro
- **Targets:** Android + JVM (native crashes and ANRs on Android only); JS when built with `-Psage.js`, for a shared crash-log screen (the contracts
  and the drain only)
- **Source sets:** `commonMain`; `jvmSharedMain` (`src/main/java`) for the handler and the files; `androidMain` for
  the exit records
- **SAGE dependencies:** `:common:telemetry` (`api`, in public signatures); `:common:atomic-files` and
  `:common:di` in `jvmSharedMain`
- **Tests:** `commonTest` pins the drain, clock and consent changes included; `src/test/java` pins the handler, the structural stack, the stored format against a
  literal report, and the whole encoded `crash` record from a thrown exception to the request;
  `androidHostTest` pins the exit records the same way, on a tombstone and an ANR trace made up by hand with private text
  in every field that can hold any. Reading a real `ApplicationExitInfo` needs a device and has no test. Run them with
  `./gradlew :common:crash:check`, and with `-Psage.js=true :common:crash:jsTest` for JS.
- **Split:** the contracts and the implementation share this module, for the reason `:common:telemetry` is
  one module (ADR 0001): what a crash may say must not vary by app.
