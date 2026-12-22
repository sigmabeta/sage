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
| `Telemetry.kt` | `interface Telemetry`: `recordAppOpen`, `recordScreenView(destination)`, `recordError(operation)`, `recordSearch(resultCount, destination)`, `recordAction(action, detail)` and `record(event)` for the app's own Events. Every path checks consent, returns at once and never throws. A destination is sent as its simple class name only. |
| `TelemetryAction.kt` | `interface TelemetryAction`, implemented by the app's enum of allowed actions. `recordAction` accepts only enum entries. |
| `TelemetryDetail.kt` | An action's detail. `TelemetryDetail.of(…)` takes enums and booleans and nothing else: `album`, `on`, `kind=album`, `large_font=on`. |
| `TelemetryConsent.kt` | `interface TelemetryConsent` (`enabled`, `isEnabled()`, `setEnabled()`) and `AlwaysOnTelemetryConsent` for servers. |
| `StorageTelemetryConsent.kt` | The stored choice, under `setting.telemetry.enabled`. On by default, but reads as off until the stored value has loaded. |
| `InstallIdStore.kt` | The Install id: a random UUID made on first read and kept under `telemetry.install_id`. |
| `TelemetrySession.kt` | This launch's Session id, in memory only. |
| `TelemetryEndpoint.kt` | The collector's URL and write token. A blank URL turns reporting off; `toString()` hides the token. |
| `TelemetryResourceAttributes.kt` | `TelemetryPlatform` (`android`, `desktop`, `web`, `server`) and `TelemetryDevice`. They are sent with every Event as `session.id`, `app.platform`, `os.version`, `device.model.identifier`, `device.abi` and `telemetry.schema_version`; a blank fact is sent as `unknown`. |
| `androidTelemetryDevice()`, `jvmTelemetryDevice(platform)`, `browserTelemetryDevice()` | The device facts, one function per platform source set. |
| `TelemetryReporter.kt` | One launch's reporter. `telemetry` and `analytics` are usable at once; `start()` waits for the Install id and the stored consent, records `app_open` (never on a `SERVER`) and starts sending. |
| `TelemetryErrorForwarder.kt` | Turns errors a logger records into `error` Events that carry only the logger's tag: once per tag, at most 20 per Session, and nothing for an error logged while another is being recorded. |
| `TelemetryHatchet.kt` | `TelemetryHatchet` decorates a fixed-tag logger (the browser's); `withoutTelemetry()` is a logger's view that forwards nothing. |
| `TelemetryJvmHatchet.kt`, `TelemetryAndroidHatchet.kt` | The desktop/server and Android loggers. They subclass SAGE's so each line keeps its caller's tag. |
| `TelemetryBindings.kt` | Opt-in Metro containers: `TelemetryBindings`, plus `StoredTelemetryConsentBindings` (apps with a UI) or `AlwaysOnTelemetryConsentBindings` (servers). |
| `SinkTelemetry.kt`, `DeferredTelemetrySink.kt`, `ContentFreeAnalytics.kt`, `UnforwardedHatchet.kt` | *internal*. The facade over the reporter's sink; the holder for Events recorded before the reporter is up (the first 64); the `Analytics` that drops error messages and text screen arguments; the loggers' unforwarded view. |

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
   must already bind `Storage` and the app's `CoroutineScope`.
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
- **Server.** It sends errors and never `app_open`, and has no consent switch. It still needs a
  `Storage` that outlives a restart (`PropertiesFileStorage`), or each start gets a new Install id. Its
  endpoint comes from its own running configuration, never from the build.

## Rules to know

- **Before consent has loaded, consent is off.** What is recorded in that moment is dropped, not held.
  A stored opt-out therefore never sends anything, `app_open` included.
- **Turning consent off** stops recording at once; the reporter deletes its queue on the next flush.
- **No free text.** `recordError` takes a tag, never a message. The bound `Analytics` sends an `error`
  Event with only the operation for `logError`, and no argument for a screen opened with
  `SageAction.InitWithString`.
- **The reporter's own failures** are logged through `withoutTelemetry()` and never become Events.
- **Stored keys and wire names are fixed.** Installed apps already use them. The tests pin the literals.

## Module facts

- **Plugins:** `sage.kmp`, `sage.kmp.js`, Metro
- **Targets:** Android + JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`; `jvmSharedMain`, `jvmMain`, `androidMain` and `jsMain` for the
  stack-tagged loggers and the device facts
- **SAGE dependencies:** `:common:analytics-http`, `:common:logging`, `:common:storage:common` (all
  `api`, in public signatures), `:common:di`
- **Tests:** `commonTest` pins the Events, the whole `app_open` request, the storage keys, consent
  loading, server behaviour, error forwarding and the graph bindings, using Ktor's mock engine and
  okio's `FakeFileSystem`; `jvmTest` and `androidHostTest` pin the loggers' tags. Run them with
  `./gradlew :common:telemetry:check`, and with `-Psage.js=true :common:telemetry:jsTest` for JS.
- **Split:** the contract and the implementation share this module, an exception to the
  `:api`/`:real` split: consent and redaction must not vary by app, so there is one implementation.
