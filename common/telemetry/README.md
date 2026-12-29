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
| `Telemetry.kt` | `interface Telemetry`: `recordAppOpen`, `recordScreenView(destination)`, `recordError(operation)`, `recordCrash(crash)`, `recordSearch(resultCount, destination)`, `recordAction(action, detail)` and `record(event)` for the app's own Events. Every path checks consent, returns at once and never throws. `recordError` and `recordCrash` return whether the Event was recorded: not with consent off or in a silent build. `isReporting` says whether this is a Reporting build: a release or nightly version with an endpoint. A destination is sent as its simple class name only, so [give each screen its own class](#screens). |
| `ScreenViewRecorder.kt` | Records the screens a navigation shell settles on; [use it in a shell](#screens). |
| `TelemetryAction.kt` | `interface TelemetryAction`, implemented by the app's enum of allowed actions. `recordAction` accepts only enum entries. |
| `TelemetryDetail.kt` | An action's detail. `TelemetryDetail.of(…)` takes enums and booleans and nothing else: `album`, `on`, `kind=album`, `large_font=on`. |
| `TelemetryConsent.kt` | `interface TelemetryConsent` (`enabled`, `isEnabled()`, `setEnabled()`) and `AlwaysOnTelemetryConsent` for servers. |
| `StorageTelemetryConsent.kt` | The stored choice, under `setting.telemetry.enabled`. On by default, but reads as off until the stored value has loaded, and if it can't be read. The last choice wins, on disk too, even if saves land late or out of order; where storage can't say who wrote a value, off wins. |
| `InstallIdStore.kt` | The Install id: a random UUID made on first read and kept under `telemetry.install_id`. Android's backup can restore it on another device, which then has the same id; an app that allows backup should say so on its privacy page. |
| `TelemetrySession.kt` | This launch's Session id, in memory only. |
| `TelemetryEndpoint.kt` | The collector's URL and write token. A blank URL turns reporting off, and a dev or malformed version sends nothing even with one; `toString()` hides the token. |
| `androidTelemetryEndpoint(context)`, `browserTelemetryEndpoint()`, `serverTelemetryEndpoint(environment)` | Read the endpoint the build or the server was given; blank when it was given none. They never throw and log nothing. |
| `TelemetryResourceAttributes.kt` | `TelemetryPlatform` (`android`, `desktop`, `web`, `server`) and `TelemetryDevice`. They are sent with every Event as `session.id`, `app.platform`, `os.version`, `device.model.identifier`, `device.abi` and `telemetry.schema_version`; a blank fact is sent as `unknown`. |
| `androidTelemetryDevice()`, `jvmTelemetryDevice(platform)`, `browserTelemetryDevice()` | The device facts, one function per platform source set. |
| `TelemetryReporter.kt` | One launch's reporter. `telemetry` and `analytics` are usable at once; `start()` waits for the Install id and the stored consent, records `app_open` (never on a `SERVER`) and starts sending. It reports only when the version in `AppInfo` is a release or nightly ([`:common:appinfo`'s `appVersionKind`](../appinfo/README.md#contents)) and an endpoint was configured; otherwise it is inert and `start()` logs once at INFO why nothing is sent, touching no queue, Install id or consent. |
| `TelemetryErrorForwarder.kt` | Turns errors a logger records into `error` Events that carry only the logger's tag: once per tag, at most 20 per Session (an error dropped for consent counts for neither), and nothing for an error logged while another is being recorded. |
| `TelemetryCrash.kt` | What a `crash` Event says: exception type (or signal, or `ANR`), thread, stack, recent errors' tags, and when it happened. |
| `TelemetryCrashFields.kt` | Reduces a crash to those fields: a stack has frames and types only, and what can't be told from a message is dropped. Script URLs keep only the file name; server names are taken out of thread names. |
| `BrowserCrash.kt`, `BrowserCrashListeners.kt`, `PendingCrashes.kt` | The browser's crashes: `installBrowserCrashListeners` (in `jsMain`) listens for `error` and `unhandledrejection`, `browserCrash` reduces them, and `PendingCrashes` holds the first five until Telemetry and the stored consent are up, then sends each once and at most 20 a Session. |
| `TelemetryHatchet.kt` | `TelemetryHatchet` decorates a fixed-tag logger (the browser's); `withoutTelemetry()` is a logger's view that forwards nothing. |
| `TelemetryJvmHatchet.kt`, `TelemetryAndroidHatchet.kt` | The desktop/server and Android loggers. They subclass SAGE's so each line keeps its caller's tag. |
| `TelemetryBindings.kt` | Opt-in Metro containers: `TelemetryBindings`, plus `StoredTelemetryConsentBindings` (apps with a UI) or `AlwaysOnTelemetryConsentBindings` (servers). |
| `SinkTelemetry.kt`, `DeferredTelemetrySink.kt`, `ErrorAnalytics.kt`, `ErrorEvents.kt`, `OncePerSession.kt`, `UnforwardedHatchet.kt` | *internal*. The facade over the reporter's sink; the holder for Events recorded with consent on before the reporter is up (the first 64); the `Analytics` that sends errors only; the loggers' unforwarded view. `ErrorEvents` is the once-per-operation rule and cap, shared by the forwarder and `Analytics.logError`; each has its own count. `OncePerSession` is the limit under it, and under `PendingCrashes`. |
| `ContainedFailure.kt` | `containFailure` and `containNonSuspending`: run code that must not take the app down. For SAGE modules that feed Telemetry, not for apps. |
| `consumer-rules.pro` | Keeps the class names Telemetry sends, in consumers' R8 builds. |

## Why depend on this module

Feature code depends on it for `Telemetry` and `TelemetryConsent`. An app's composition root depends on
it to build the `TelemetryReporter`. Use `FakeTelemetry` and `FakeTelemetryConsent` from
`:testing:test-support` in tests.

### Testing a whole graph

- **Over real HTTP:** `TestCollector`, also in [`:testing:test-support`](../../testing/test-support/README.md#testing-what-an-app-graph-sends),
  is a collector on the loopback address for Android host and JVM tests.
- **On virtual time:** give Ktor's `MockEngine` the test's dispatcher (`engine { dispatcher = StandardTestDispatcher(testScheduler) }`).
  On its default one, requests run in real time and `advanceTimeBy` doesn't wait for them.
- Only what was recorded before the reporter came up goes out with `app_open`, in the first request. Later Events wait for
  the next flush: 60 seconds, or 5 in a browser.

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

### 1. Dependencies

In the app module, which applies the Metro plugin (`alias(libs.plugins.metro)`) for its graph:

```kotlin
implementation(libs.sage.common.telemetry)
implementation(libs.sage.common.di)                   // AppScope
implementation(libs.sage.common.crash)                // Android, desktop, server
implementation(libs.sage.common.coroutines.bindings)  // unless the graph has its own SageDispatchers and CoroutineScope
implementation(libs.ktor.client.okhttp)               // Android, desktop, server; the browser uses libs.ktor.client.js
```

The browser needs [two more](#browser).

An Android app also needs the `INTERNET` permission in its manifest. SAGE doesn't declare it, and without it every request
fails:

```xml
<uses-permission android:name="android.permission.INTERNET" />
```

### 2. The endpoint

Turn on `telemetryEndpoint` in the app module, as [Telemetry endpoint](../../docs/convention-plugins.md#telemetry-endpoint)
describes. An app that already has a task writing its own `telemetry.properties` must delete that task, and its use of any
Gradle property for the endpoint, first: the app must have one such asset, and the plugin's is blank in every build type
but `release`. Then read it with the platform's function:

| | Setting | Endpoint |
| --- | --- | --- |
| Android | `sageAndroidApp { telemetryEndpoint = true }` | `androidTelemetryEndpoint(context)` |
| Desktop | `sageDesktopApp { telemetryEndpoint = true }` | `TelemetryEndpoint(TelemetryBuildConfig.URL, TelemetryBuildConfig.TOKEN)` |
| Browser | `sageJsApp { telemetryEndpoint = true }`, and the script tag in `index.html` | `browserTelemetryEndpoint()` |
| Server | none: `SAGE_TELEMETRY_URL` and `SAGE_TELEMETRY_TOKEN` where it runs | `serverTelemetryEndpoint(System::getenv)` |

All four are blank, and the app silent, when nothing was given. A dev build, or any version that is neither a release
nor a nightly, is silent even when an endpoint was given. The URL is used as written, so give the whole path, without
a slash at the end: `https://collector.example.com/v1/logs`.

### 3. The graph

List `TelemetryBindings`, one consent container, and `CrashBindings` where there is one. They need these bindings
from the graph:

| Binding | Where it comes from |
| --- | --- |
| `Storage` | `:common:storage:common`; it must outlive a restart |
| `SageDispatchers`, `CoroutineScope` | [`:common:coroutines-bindings`](../coroutines-bindings/README.md): `JvmDispatcherBindings` (the browser: `AllDefaultDispatcherBindings`) and `AppScopeBindings` |
| `AppInfo` | the build's version and branch, sent with every Event: Android `readAppInfo` ([`:common:appinfo`](../appinfo/README.md)), desktop `DesktopBuildInfo`, browser `WebBuildInfo`, server its jar's [`Implementation-Version`](../../docs/app-versioning.md). `isDebug` is sent as the environment, `debug` or `release`: Android passes `BuildConfig.DEBUG`, the others `isDevelopmentBuild(versionName)` |
| `Hatchet` | the platform's Telemetry logger, below |

**Remove the app's own `Analytics` provider.** `TelemetryBindings` binds one, and Metro refuses two.

A desktop app's bindings:

```kotlin
@SingleIn(AppScope::class)
@DependencyGraph(
    AppScope::class,
    bindingContainers = [
        JvmDispatcherBindings::class,
        AppScopeBindings::class,
        TelemetryBindings::class,
        StoredTelemetryConsentBindings::class,
        CrashBindings::class,
        MyTelemetryBindings::class,
        MyPlatformBindings::class, // Storage, AppInfo, CrashDirectory
    ],
)
interface MyGraph {
    val crashReporter: CrashReporter
    val crashTelemetryDrain: CrashTelemetryDrain
    val telemetryReporter: TelemetryReporter
    val errorForwarder: TelemetryErrorForwarder
    val scope: CoroutineScope
    val dispatchers: SageDispatchers
}

@BindingContainer
object MyTelemetryBindings {
    // One for the app: it counts what it has sent, and the logger and the launch code must share it.
    @Provides
    @SingleIn(AppScope::class)
    fun provideErrorForwarder(): TelemetryErrorForwarder = TelemetryErrorForwarder()

    @Provides
    @SingleIn(AppScope::class)
    fun provideHatchet(errorForwarder: TelemetryErrorForwarder): Hatchet = TelemetryJvmHatchet("MyApp", errorForwarder)

    @Provides
    @SingleIn(AppScope::class)
    fun provideTelemetryReporter(
        session: TelemetrySession,
        installIdStore: InstallIdStore,
        consent: TelemetryConsent,
        appInfo: AppInfo,
        scope: CoroutineScope,
        dispatchers: SageDispatchers,
        hatchet: Hatchet,
    ): TelemetryReporter = TelemetryReporter(
        serviceName = "my-app",
        endpoint = TelemetryEndpoint(TelemetryBuildConfig.URL, TelemetryBuildConfig.TOKEN),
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
}
```

What differs by platform:

| | Android | Desktop | Browser | Server |
| --- | --- | --- | --- | --- |
| `device` | `androidTelemetryDevice()` | `jvmTelemetryDevice(DESKTOP)` | `browserTelemetryDevice()` | `jvmTelemetryDevice(SERVER)` |
| Logger | `TelemetryAndroidHatchet(enabled, "MyApp", errorForwarder)` | `TelemetryJvmHatchet("MyApp", errorForwarder)` | `TelemetryHatchet(ConsoleHatchet("MyApp"), errorForwarder)` | `TelemetryJvmHatchet("my-server", errorForwarder)` |
| Engine | `OkHttp` | `OkHttp` | `Js` | `OkHttp`, or any JVM engine |
| File system | `FileSystem.SYSTEM` | `FileSystem.SYSTEM` | `FakeFileSystem()` | `FileSystem.SYSTEM` |
| Queue | `noBackupFilesDir/telemetry/queue.jsonl` | `<app data>/telemetry/queue.jsonl` | `/telemetry/queue.jsonl` | `<data dir>/telemetry/queue.jsonl` |
| Consent container | stored | stored | stored | always on |
| Start it in | `Application.onCreate` | `main` | `main`, once the graph exists | `main` |

On Android the queue goes in `context.noBackupFilesDir`, not `filesDir`. By default Android backs up `filesDir` and copies it to
a new device, where the queued Events would be sent a second time. An app that already keeps its queue in `filesDir` must
move or delete the old `telemetry` folder when it changes, before the reporter starts. The
[crash files](../crash/README.md#integrating-it) go there too, for a stronger reason: they hold whole exception messages.

### 4. At launch

```kotlin
graph.crashReporter.install() // first, so a failing start is seen
graph.telemetryReporter.start()
graph.errorForwarder.attach(graph.telemetryReporter.telemetry)
graph.scope.launch(graph.dispatchers.disk) { graph.crashTelemetryDrain.run() }
```

Do this in every build, a silent one too; see [`:common:crash`](../crash/README.md), which also says where the crash files
go and how Android sends [native crashes and ANRs](../crash/README.md#native-crashes-and-anrs). An app with a UI then adds the
switch: [Privacy and Telemetry consent](../ui/settings-screen/README.md#privacy-and-telemetry-consent).

### Server

It sends errors and crashes and never `app_open`: the reporter doesn't record it, and the server's own code must not call
`recordAppOpen()`. It lists `AlwaysOnTelemetryConsentBindings` and has no switch. It still needs a `Storage` that outlives a
restart (`PropertiesFileStorage`), or each start gets a new Install id. Its endpoint comes from where it runs, never from
the build. A server that starts builds itself must read it from its configuration file and make its own
`TelemetryEndpoint`, so that no build inherits the variables.

### Browser

okio has no file system for the browser, so the queue lives in memory, in okio's `FakeFileSystem`, and unsent Events are
lost with the tab. The reporter therefore sends every 5 seconds in a browser, not every 60 as elsewhere; with nothing
queued it makes no request, and a failed send still waits for the backoff. Nothing is sent as the page closes, so the
Events of a visit's last few seconds can be lost. The Install id and the consent persist in the app's `Storage`. In `jsMain`:

```kotlin
implementation(libs.okio.fakefilesystem)
npm("os-browserify", "0.3.0")
```

okio's bundle asks for three Node modules that webpack doesn't supply, so add `webpack.config.d/okio-node-polyfills.js`:

```js
config.resolve = config.resolve || {};
config.resolve.fallback = config.resolve.fallback || {};
config.resolve.fallback.path = false;
config.resolve.fallback.fs = false;
// okio calls os.tmpdir() while it loads, so this one must exist.
config.resolve.fallback.os = require.resolve('os-browserify/browser');
```

The crash listeners must be there before the graph, and they need the logger. So `main` makes the logger and passes it in,
and the graph has no provider for it:

```kotlin
@DependencyGraph.Factory
fun interface Factory {
    fun create(@Provides hatchet: Hatchet): MyWebGraph
}
```

```kotlin
fun main() {
    val errorForwarder = TelemetryErrorForwarder()
    val hatchet = TelemetryHatchet(ConsoleHatchet("MyApp"), errorForwarder)
    val crashes = PendingCrashes()
    installBrowserCrashListeners(crashes, hatchet) // before the graph, so a failing start is seen

    val graph = createGraphFactory<MyWebGraph.Factory>().create(hatchet)
    val telemetry = graph.telemetryReporter.telemetry
    graph.telemetryReporter.start()
    errorForwarder.attach(telemetry)
    graph.scope.launch { crashes.attach(telemetry, graph.telemetryConsent) }
    // … show the app
}
```

The reporter takes `browserTelemetryEndpoint()`, `HttpClient(Js)`, `FakeFileSystem()` and
`"/telemetry/queue.jsonl".toPath()`.

A server that serves the browser bundle should return `Cache-Control: no-cache` for
`telemetry-config.js`, since it holds the endpoint and write token and changes with a deployment.
`:common:server-support`'s `spaBundle` does this by default, for `telemetry-config.js`,
`build-info.js` and the shell (`index.html`, also when served for an app route). The server sends
no `ETag` or `Last-Modified`, so `no-cache` means a full download each time. 404s and
`missingBundle` responses are not given the header.

`ConsoleHatchet` has one fixed tag, which is the `operation` of every error it logs. An operation is sent once a
Session, so in a browser all logged errors together make one `error` Event. `recordError` and `Analytics.logError` name
their own operation and are not affected.

### Browser crashes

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

- **Only release and nightly builds report.** The decision is in `TelemetryReporter`, from
  `AppInfo.versionName`'s kind ([`appVersionKind`](../appinfo/README.md#contents)), on every platform
  including servers, not from `isDebug`, the build type or the endpoint. A dev build (`0.0.0-dev`) or a
  malformed version with an endpoint creates no queue file, makes no request and records nothing; `start()`
  logs one INFO line saying why. It leaves the Install id, stored consent and any queue from an earlier
  reporting build untouched. Its crash drain treats it as silent and clears the markers, so a later build
  cannot send crashes from the dev session.
- **Before consent has loaded, consent is off.** What is recorded in that moment is dropped, not held.
  A stored opt-out therefore never sends anything, `app_open` included. It can also lose the first `screen_view`, which
  `ScreenViewRecorder` prevents by waiting.
- **Turning consent off** stops recording at once; the reporter deletes its queue on the next flush.
- **No free text.** `recordError` takes a tag, never a message, and a crash keeps no message either.
- **The bound `Analytics` sends errors only.** `logError` sends an `error` Event with only the operation, under the same
  once-per-operation rule and cap as logged errors. The screen views, actions, events and refreshes that SAGE's
  ViewModels report to it are dropped: every tap would fill the queue and push out crashes. Record screens
  [as below](#screens) and the actions you chose with `recordAction`. `:common:analytics-http` on its own is different: it
  sends all five as `sage.*` events, `sage.error` with both messages redacted.
- **Failing storage** never reaches the app: it is logged, and consent or the whole launch stays off.
- **The reporter's own failures** are logged through `withoutTelemetry()` and never become Events.
- **Slow composables are not errors.** `:common:ui:perf-compose` logs at WARN at most, and names the error threshold in the message when it is crossed. An app that provides its Telemetry logger to `LocalLogger` sends no `error` Event for a slow screen or component.
- **Stored keys and wire names are fixed.** Installed apps already use them. The tests pin the literals.

## Screens

An app with a navigation shell records its screens in one place, the shell, with `ScreenViewRecorder`. `TelemetryBindings`
binds one:

```kotlin
val shown = remember { MutableStateFlow<MyScreen?>(null) } // the shell sets it from its routes; null for no screen
LaunchedEffect(screenViewRecorder) { screenViewRecorder.follow(shown) }
```

Calling `recordScreenView` on every route change instead goes wrong in two ways. A deep link or a restored route passes
through the first tab on its way, and each step would count; the recorder counts a screen only once it has stayed for half a
second, and allows for a first frame that blocks the main thread longer than that. And the first screen is shown before the stored consent has loaded, so it would be dropped; the recorder waits.

What is sent is the destination's simple class name, so give each screen its own object or class. **Don't use an enum:**
every entry sends the enum's own name, and as one screen in a row is sent once, only the first is sent at all.

```kotlin
sealed interface MyScreen {
    data object Home : MyScreen           // sent as "Home"
    data class Detail(val id: Long) : MyScreen // sent as "Detail", without the id
}
```

## Class names in a minified app

`screen` is a class's simple name, and `operation` is usually the name of the class that logged the
error. This module's `consumer-rules.pro` keeps the names of SAGE's own classes. Nothing marks an app's route keys or the
classes that log, so an Android app, whose release `sage.android.app` minifies by default,
must keep those names in its `proguard-rules.pro`:

```proguard
# Every class that logs errors, and route keys that are top-level classes.
-keepnames class com.example.myapp.**

# Route keys nested in another class, as in MyScreen above.
-keep class com.example.myapp.MyScreen
-keep class com.example.myapp.MyScreen$*
```

Without the first rule those Events carry obfuscated names that change with every release. A nested route key needs the
other two as well: with `-keepnames` alone R8 can remove the outer class and the link to it, and `Home` is sent as
`MyScreen$Home`. Action and detail names need no rule.

A `crash` Event is sent as the minified app sees it:

- `exception_class` is readable for every exception, a library's included:
  [`sage.android.app`'s shared rules](../../docs/convention-plugins.md#minified-releases) keep their names.
- In `stack`, exceptions, SAGE's classes and, with the rules above, the app's are readable, but `-keepnames class` keeps
  no method names. The shared rules keep line numbers and replace every file name with `SourceFile`. Inlined frames are
  missing.

To read such a stack, run it through R8's `retrace` with the `mapping.txt` of the release that sent it, which
the Event's `service.version` and `sage.version_code` name. `collectReleaseApks` puts that file, gzipped, beside the
release's APKs (see [Release APKs](../../docs/app-versioning.md#release-apks)), so publish it with them. An app shipped
another way must keep the file of each release itself.

## Module facts

- **Plugins:** `sage.kmp`, `sage.kmp.js`, Metro
- **Targets:** Android + JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`; `jvmMain`, `androidMain` and `jsMain` for the
  stack-tagged loggers, the device facts, the endpoint readers and the browser's crash listeners
- **SAGE dependencies:** `:common:analytics-http`, `:common:logging`, `:common:storage:common` (all
  `api`, in public signatures), `:common:di`; on Android `:android:logging` (`api`), whose
  `AndroidHatchet` the Android logger extends
- **Tests:** `commonTest` pins the Events, the whole `app_open` request, the storage keys, consent
  loading, the version gate on every platform, the flush intervals, the screen recorder, server behaviour, error
  forwarding, crashes and the graph bindings, using Ktor's mock engine and
  okio's `FakeFileSystem`; `jvmTest` and `androidHostTest` pin the loggers' tags, `jsTest` the browser listeners, and all three their platform's endpoint reader, on
  the text the plugins write. Reading the Android asset itself needs a device and has no test. Run them with
  `./gradlew :common:telemetry:check`, and with `-Psage.js=true :common:telemetry:jsTest` for JS.
- **Split:** the contract and the implementation share this module, an exception to the
  `:api`/`:real` split recorded in ADR 0001: consent and redaction must not vary by app.
