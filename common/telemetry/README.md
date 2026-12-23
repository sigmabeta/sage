# `:common:telemetry`

> Everything app-neutral about an app's **Telemetry**: identity, consent, the Event facade and the reporter start-up, over `:common:analytics-http`.

An app supplies its service name, endpoint, Ktor engine, file system and queue path, and gets a
`Telemetry` to record **Events** with. This module owns the parts that must not differ between apps:
the **Install id**, the **Session**, **Telemetry consent**, the wire names, and the rule that no free
text leaves the device. See
[ADR 0001](../../docs/adr/0001-telemetry-is-shared-and-silent-by-default.md) for why.

## Contents

| File | What it is |
| --- | --- |
| `Telemetry.kt` | `interface Telemetry`: `recordAppOpen`, `recordScreenView(destination)`, `recordError(operation)`, `recordCrash(crash)`, `recordSearch(resultCount, destination)`, `recordAction(action, detail)` and `record(event)` for the app's own Events. Every path checks consent, returns at once and never throws. `recordError` and `recordCrash` return whether consent let the Event through. A destination is sent as its simple class name only. |
| `TelemetryAction.kt` | `interface TelemetryAction`, implemented by the app's enum of allowed actions. `recordAction` accepts only enum entries. |
| `TelemetryDetail.kt` | An action's detail. `TelemetryDetail.of(…)` takes enums and booleans and nothing else: `album`, `on`, `kind=album`, `large_font=on`. |
| `TelemetryConsent.kt` | `interface TelemetryConsent` (`enabled`, `isEnabled()`, `setEnabled()`) and `AlwaysOnTelemetryConsent` for servers. |
| `StorageTelemetryConsent.kt` | The stored choice, under `setting.telemetry.enabled`. On by default, but reads as off until the stored value has loaded, and if it can't be read. The last choice wins, on disk too, even if saves land late or out of order; where storage can't say who wrote a value, off wins. |
| `InstallIdStore.kt` | The Install id: a random UUID made on first read and kept under `telemetry.install_id`. |
| `TelemetrySession.kt` | This launch's Session id, in memory only. |
| `TelemetryEndpoint.kt` | The collector's URL and write token. A blank URL turns reporting off; `toString()` hides the token. |
| `TelemetryResourceAttributes.kt` | `TelemetryPlatform` (`android`, `desktop`, `web`, `server`) and `TelemetryDevice`. They are sent with every Event as `session.id`, `app.platform`, `os.version`, `device.model.identifier`, `device.abi` and `telemetry.schema_version`; a blank fact is sent as `unknown`. |
| `androidTelemetryDevice()`, `jvmTelemetryDevice(platform)`, `browserTelemetryDevice()` | The device facts, one function per platform source set. |
| `TelemetryReporter.kt` | One launch's reporter. `telemetry` and `analytics` are usable at once; `start()` waits for the Install id and the stored consent, records `app_open` (never on a `SERVER`) and starts sending. |
| `TelemetryErrorForwarder.kt` | Turns errors a logger records into `error` Events that carry only the logger's tag: once per tag, at most 20 per Session (an error dropped for consent counts for neither), and nothing for an error logged while another is being recorded. |
| `TelemetryCrash.kt` | What a `crash` Event says: exception type (or signal, or `ANR`), thread, stack, recent errors' tags, and when it happened. |
| `TelemetryCrashFields.kt` | Reduces a crash to those fields: a stack has frames and types only, and what can't be told from a message is dropped. Script URLs keep only the file name; server names are taken out of thread names. |
| `BrowserCrash.kt`, `BrowserCrashListeners.kt`, `PendingCrashes.kt` | The browser's crashes: `installBrowserCrashListeners` (in `jsMain`) listens for `error` and `unhandledrejection`, `browserCrash` reduces them, and `PendingCrashes` holds the first five until Telemetry and the stored consent are up, then sends each once and at most 20 a Session. |
| `TelemetryHatchet.kt` | `TelemetryHatchet` decorates a fixed-tag logger (the browser's); `withoutTelemetry()` is a logger's view that forwards nothing. |
| `TelemetryJvmHatchet.kt`, `TelemetryAndroidHatchet.kt` | The desktop/server and Android loggers. They subclass SAGE's so each line keeps its caller's tag. |
| `TelemetryBindings.kt` | Opt-in Metro containers: `TelemetryBindings`, plus `StoredTelemetryConsentBindings` (apps with a UI) or `AlwaysOnTelemetryConsentBindings` (servers). |
| `SinkTelemetry.kt`, `DeferredTelemetrySink.kt`, `ContentFreeAnalytics.kt`, `ErrorEvents.kt`, `OncePerSession.kt`, `UnforwardedHatchet.kt` | *internal*. The facade over the reporter's sink; the holder for Events recorded with consent on before the reporter is up (the first 64); the `Analytics` that sends type names only; the loggers' unforwarded view. `ErrorEvents` is the once-per-operation rule and cap, shared by the forwarder and `Analytics.logError`; each has its own count. `OncePerSession` is the limit under it, and under `PendingCrashes`. |
| `ContainedFailure.kt` | `containFailure` and `containNonSuspending`: run code that must not take the app down. For SAGE modules that feed Telemetry, not for apps. |
| `consumer-rules.pro` | Keeps the class names Telemetry sends, in consumers' R8 builds. |

## Why depend on this module

Feature code depends on it for `Telemetry` and `TelemetryConsent`. An app's composition root depends on
it to build the `TelemetryReporter`. Use `FakeTelemetry` and `FakeTelemetryConsent` from
`:testing:test-support` in tests.

## Declaring an app's own actions and Events

```kotlin
enum class MyAction(override val wireName: String) : TelemetryAction {
    FAVORITE_TOGGLED("favorite_toggled"),
    SETTING_CHANGED("setting_changed"),
}

telemetry.recordAction(MyAction.FAVORITE_TOGGLED, TelemetryDetail.of(DetailName.KIND, Kind.ALBUM))
telemetry.recordAction(MyAction.SETTING_CHANGED, TelemetryDetail.of(Setting.LARGE_FONT, true))

// An Event of the app's own. The app vouches that its attributes are content-free.
fun Telemetry.recordImportFinished(files: Long) =
    record(TelemetryEvent("import_finished", attributes = mapOf("files" to TelemetryValue.Integer(files))))
```

## Integrating it

Every app does the same four things:

1. List `TelemetryBindings` and one consent container in the graph's `bindingContainers`. The graph
   must already bind `Storage`; the stored-consent container also needs the app's `CoroutineScope` and
   `Hatchet`.
2. Provide one `TelemetryReporter`, `@SingleIn(AppScope::class)`, with the platform's row below.
3. Make one `TelemetryErrorForwarder` and give it to the app's logger.
4. At launch, call `reporter.start()` and `errorForwarder.attach(reporter.telemetry)`.

```kotlin
@Provides
@SingleIn(AppScope::class)
fun provideTelemetryReporter(/* the graph's bindings */): TelemetryReporter = TelemetryReporter(
    serviceName = "sage-sample",
    endpoint = TelemetryEndpoint(url = endpointUrl, token = endpointToken), // blank unless a Reporting build
    device = jvmTelemetryDevice(TelemetryPlatform.DESKTOP),
    session = session,
    installIdStore = installIdStore,
    consent = consent,
    appInfo = appInfo,
    httpClient = { HttpClient(OkHttp) },
    fileSystem = FileSystem.SYSTEM,
    queuePath = File(appDataDir, "telemetry/queue.jsonl").toOkioPath(),
    scope = scope,
    dispatchers = dispatchers,
    hatchet = hatchet,
)
```

| | Android | Desktop | Browser | Server |
| --- | --- | --- | --- | --- |
| `device` | `androidTelemetryDevice()` | `jvmTelemetryDevice(DESKTOP)` | `browserTelemetryDevice()` | `jvmTelemetryDevice(SERVER)` |
| Logger | `TelemetryAndroidHatchet(enabled, "MyApp", forwarder)` | `TelemetryJvmHatchet("MyApp", forwarder)` | `TelemetryHatchet(ConsoleHatchet("MyApp"), forwarder)` | `TelemetryJvmHatchet("my-server", forwarder)` |
| Engine | OkHttp | OkHttp | `Js` | any JVM engine |
| File system | `FileSystem.SYSTEM` | `FileSystem.SYSTEM` | an in-memory one | `FileSystem.SYSTEM` |
| Queue | `filesDir/telemetry/queue.jsonl` | `<app data>/telemetry/queue.jsonl` | `/telemetry/queue.jsonl` | `<data dir>/telemetry/queue.jsonl` |
| Consent container | stored | stored | stored | always on |
| Start it in | `Application.onCreate` | `main` | `main`, once the graph exists | `main` |

- **Browser.** The queue lives in memory, so unsent Events are lost with the tab. The Install id and
  the consent persist in the app's `Storage`.
- **Crashes.** Android, desktop and server add [`:common:crash`](../crash/README.md), which on Android can also
  send [native crashes and ANRs](../crash/README.md#native-crashes-and-anrs). The browser needs
  nothing more than the listeners below.
- **Server.** It sends errors and crashes and never `app_open`: the reporter doesn't record it, and the server's own
  code must not call `recordAppOpen()`. It has no consent switch. It still needs a `Storage` that
  outlives a restart (`PropertiesFileStorage`), or each start gets a new Install id. Its endpoint comes
  from its own running configuration, never from the build.

### Browser crashes

```kotlin
fun main() {
    val crashes = PendingCrashes()
    installBrowserCrashListeners(crashes, hatchet) // before anything else, so a failing start is seen
    // … build the graph and start the reporter, then:
    scope.launch { crashes.attach(graph.telemetryReporter.telemetry, graph.telemetryConsent) }
}
```

A page has no next launch to wait for, so its crashes are sent as they happen, without waiting for the next
batch. A page also lives on after one: a crash with the same class and top frame is sent once, and at most 20
are sent in a Session. Without a stack the class is all there is, so then one per class is sent. `attach` waits for the stored
consent, so launch it rather than hold up the start.

Nothing is read from a thrown value that isn't an `Error`. From an `Error`, `name` is sent if it is shaped like a
type name, so code that sets `name` to a single word of user text still sends that word: don't. The stack is
kept only if its message can be found and taken off, so an app that changes an error's `message` after creating
it normally gets no stack in Chromium browsers; setting one on an error made without any is fine. Don't cut a message short at a line break: the stack still has the
lines it lost, and any that looks exactly like a frame is sent.

## Rules to know

- **Before consent has loaded, consent is off.** What is recorded in that moment is dropped, not held.
  A stored opt-out therefore never sends anything, `app_open` included.
- **Turning consent off** stops recording at once; the reporter deletes its queue on the next flush.
- **No free text.** `recordError` takes a tag, never a message, and a crash keeps no message either. The bound `Analytics` sends type
  names: no argument of the action that opened a screen, and the simple class name of a screen id that
  is not an enum. Its `logError` sends an `error` Event with only the operation, under the same
  once-per-operation rule and cap as logged errors. `:common:analytics-http` on its own is different: it
  sends `sage.error` with both messages redacted, and `sage.action.details`.
- **Failing storage** never reaches the app: it is logged, and consent or the whole launch stays off.
- **The reporter's own failures** are logged through `withoutTelemetry()` and never become Events.
- **Stored keys and wire names are fixed.** Installed apps already use them. The tests pin the literals.

## Class names in a minified app

`screen` is a class's simple name, and `operation` is usually the name of the class that logged the
error. This module's `consumer-rules.pro` keeps the names of `SageAction`, `SageEvent` and
`AnalyticsScreenId` subtypes and of SAGE's own classes. Nothing marks an app's route keys or the
classes that log, so an Android app that uses R8 must keep those names itself:

```proguard
# Route keys passed to recordScreenView and recordSearch, and every class that logs errors.
-keepnames class com.example.myapp.**
```

Without it those Events carry obfuscated names that change with every release. Action, detail and enum
screen names need no rule.

A `crash` Event is sent as the minified app sees it:

- `exception_class` is readable for the platform's exceptions, SAGE's, and the app's own with the rule
  above. A library's exception is obfuscated unless the library keeps its name.
- In `stack`, those same classes are readable, but `-keepnames class` keeps no method names, and the file and line
  depend on the app's `SourceFile` and `LineNumberTable` attributes. Inlined frames are missing.

To read such a stack, run it through R8's `retrace` with the `mapping.txt` of the release that sent it, which
the Event's `service.version` and `sage.version_code` name. Nothing in SAGE stores that file, so keep it with
each release.

## Module facts

- **Plugins:** `sage.kmp`, `sage.kmp.js`, Metro
- **Targets:** Android + JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`; `jvmMain`, `androidMain` and `jsMain` for the
  stack-tagged loggers, the device facts and the browser's crash listeners
- **SAGE dependencies:** `:common:analytics-http`, `:common:logging`, `:common:storage:common` (all
  `api`, in public signatures), `:common:di`; on Android `:android:logging` (`api`), whose
  `AndroidHatchet` the Android logger extends
- **Tests:** `commonTest` pins the Events, the whole `app_open` request, the storage keys, consent
  loading, server behaviour, error forwarding, crashes and the graph bindings, using Ktor's mock engine and
  okio's `FakeFileSystem`; `jvmTest` and `androidHostTest` pin the loggers' tags, and `jsTest` the browser listeners. Run them with
  `./gradlew :common:telemetry:check`, and with `-Psage.js=true :common:telemetry:jsTest` for JS.
- **Split:** the contract and the implementation share this module, an exception to the
  `:api`/`:real` split recorded in ADR 0001: consent and redaction must not vary by app.
