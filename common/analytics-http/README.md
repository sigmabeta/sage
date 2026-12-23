# `:common:analytics-http`

> An `Analytics` reporter that ships telemetry to an OpenTelemetry collector as OTLP/HTTP JSON logs, through a bounded on-disk queue.

`AnalyticsHttpReporter` turns SAGE's `Analytics` calls, plus any app-specific `TelemetryEvent`s, into
OTLP `LogRecord`s and POSTs them to an OpenTelemetry collector's logs endpoint (`{"resourceLogs":[...]}`
with `Content-Type: application/json` and a bearer token). Events wait in a bounded JSON-lines queue
file, so they survive a restart and an offline spell. A batcher flushes the queue on launch, on an
interval and when the network comes online, and backs off exponentially after a failure. Delivery is
at least once. Only type names and redacted text are sent: paths and URLs are cut to their last
segment, network addresses are removed, free text is capped, and nothing is recorded or sent without consent. Everything is `commonMain`: the app supplies the Ktor engine and
the okio file system.

## Contents

| File | What it is |
| --- | --- |
| `AnalyticsHttpReporter.kt` | `class AnalyticsHttpReporter` with `analytics: Analytics`, `sink: TelemetrySink`, `start()` and `flush()`, built by `AnalyticsHttpReporter.create(config, httpClient, fileSystem, queuePath, scope, dispatchers, hatchet, networkStatusProvider = null, clock = Clock.System, timeSource = TimeSource.Monotonic)`. `clock` stamps events; the monotonic `timeSource` times the backoff. Construction does no I/O; `start()` begins the triggers; `flush()` sends what is queued now, under the same consent and backoff. A blank endpoint yields a `NoopAnalytics` and a discarding sink, with no file and no request. |
| `AnalyticsHttpConfig.kt` | `class AnalyticsHttpConfig`: endpoint, token, install id, service name, `AppInfo`, the optional `resourceAttributes`, the `consent` provider, and the queue bound (500), batch size (100), flush interval (60 s) and backoff (30 s doubling to 1 h). A plain class whose `toString()` shows the token as `***` (or `<blank>`) and the resource attribute keys, never their values. |
| `TelemetryEvent.kt` | `data class TelemetryEvent(name, severity, attributes, timestamp?)`: one record before encoding. A null timestamp is stamped when recorded. |
| `TelemetryValue.kt` | `sealed interface TelemetryValue`: `Text`, `Integer`, `Decimal`, `Flag`, one per OTLP `AnyValue` kind. |
| `TelemetrySeverity.kt` | `enum TelemetrySeverity` (`TRACE` … `FATAL`) with its OTLP `severityNumber`. |
| `TelemetrySink.kt` | `interface TelemetrySink { fun record(event) }`: non-suspending and never throws. App-side mappers write into it. |
| `Redaction.kt` | `redactPaths(text)`: any `scheme://` URL (`https`, `file`, `content`, …) → `scheme://…/last-segment`, percent-decoded, with userinfo, host, port, query and fragment dropped (`scheme://…` without a path) and a backslash treated as a path separator; absolute Unix, `~/` and Windows paths → file name; IPv4, IPv6 (IPv4-mapped included) and MAC addresses (with a `host/` prefix and port) → `…`, as is the host in `resolve host "…"`, `UnknownHostException: …` and `Hostname … not verified`. Other host names are kept, so class names survive. Paths are matched as space-free runs, so a path with spaces keeps the text after its first space. `capLength(text, max)` truncates with `…` without splitting a surrogate pair, and `redact(text, max = 256)` does both, cutting the text to 8 × `max` first so a huge message is redacted in bounded time. |
| `HttpAnalytics.kt` | *internal*. Maps the five `Analytics` calls onto `sage.*` events (`sage.screen_view`, `sage.action`, `sage.event`, `sage.auto_refresh`, `sage.error`), using class simple names and redacted text only. A screen id is sent as an enum's `name`, otherwise its `toString()`. |
| `OtlpJsonEncoder.kt` | *internal*. Encodes a queue entry, `{"resource":…,"logRecord":…}`: the recording build's resource (`service.name`, `service.version`, `service.instance.id`, `deployment.environment.name` and the older `deployment.environment`, `sage.version_code`, `sage.build_branch`, then the app's `resourceAttributes` in map order; a built-in key wins) and a `LogRecord` (`timeUnixNano` as a decimal string, severity, `eventName`, `body`, the `event.name` attribute and typed attributes). The envelope has one `resourceLogs` entry per distinct resource, so events queued by an earlier build go out under that build's version and attributes. The scope is `net.sigmabeta.sage.analytics.http`. |
| `TelemetryQueue.kt` | *internal*. The bounded FIFO on an okio `FileSystem`, one entry per line. It never holds more than the bound: an add past it evicts the oldest entries down to 90 % of the bound in one rewrite. It reloads after a restart, skips corrupt or unrecognised lines, and rewrites through a temp file and `atomicMove`. A batch is removed only after it is sent, so a crash in between resends it. |
| `OtlpHttpTransport.kt` | *internal*. Sends one POST and maps the outcome per the OTLP/HTTP spec: 2xx → `Sent`; 429, 502, 503, 504 and an I/O failure (Ktor timeouts included) → `Retry(afterMs)`, with `Retry-After` read by `parseRetryAfterMs`; 401 and 403 → `Unauthorized` (the batch is kept and the batcher backs off); every other status → `Rejected` (the batch is dropped). Any other failure to complete the request, including the `kotlin.Error` Ktor's JS engine throws for a failed fetch, is also a `Retry`; only cancellation propagates. |
| `Containment.kt` | *internal*. `contained` and its suspending form `containedSuspending`: run code the reporter doesn't control, log any failure with a redacted message and return a fallback. The non-suspending form catches cancellation too; the suspending one (the HTTP engine) rethrows it only when the reporter's own coroutine is cancelled. They hold the module's generic catches. |
| `ConsentCheck.kt` | *internal*. Asks the consent lambda; a throw is logged and treated as unknown. |
| `TelemetryBatcher.kt` | *internal*. Runs the flush triggers and backoff, confined to one dispatcher. Flushes never overlap. Consent is checked before every batch, and once it is off the flush clears the queue. A server `Retry-After` longer than the backoff wins, up to four times the maximum backoff. |

## Why depend on this module

Depend on `:common:analytics-http` in the app graph when the app should report usage and errors to
an OpenTelemetry collector it runs. An app that wants consent, an Install id and shared Events as
well uses `:common:telemetry`, which builds this reporter for it. Feature code keeps depending on
`:common:analytics` and the `Analytics` interface; only the composition root sees this module. Use
`sink` for app-specific telemetry that isn't an `Analytics` call.

## Using it

```kotlin
val reporter = AnalyticsHttpReporter.create(
    config = AnalyticsHttpConfig(
        endpoint = BuildConfig.TELEMETRY_ENDPOINT, // e.g. https://collector.example.com/v1/logs; blank disables
        token = BuildConfig.TELEMETRY_TOKEN,
        installId = installIdStore.get(),           // random per install, not a device id
        serviceName = "my-app",
        appInfo = appInfo,
        consent = { settings.shareUsageData },
        resourceAttributes = mapOf("session.id" to TelemetryValue.Text(sessionId)),
    ),
    httpClient = HttpClient(OkHttp),                // any Ktor engine: OkHttp, CIO, Js, ...
    fileSystem = FileSystem.SYSTEM,
    queuePath = appDataDir.toPath() / "telemetry" / "queue.jsonl",
    scope = appScope,
    dispatchers = dispatchers,
    hatchet = hatchet,
    networkStatusProvider = networkStatusProvider,  // optional
)
reporter.start()

// Bind reporter.analytics as the app's Analytics.
reporter.sink.record(
    TelemetryEvent("app.import_finished", attributes = mapOf("files" to TelemetryValue.Integer(count))),
)
```

- **Engine.** The `HttpClient` is the app's: it picks the engine and any timeouts. The transport
  maps statuses itself, whatever the client's `expectSuccess`.
- **Queue path.** Put the file in a directory the app owns, such as its data or cache directory.
  The parent directory is created on the first write. Nothing touches the file before the first
  recorded event or flush.
- **Browser.** okio has no `FileSystem.SYSTEM` for the browser. Pass an in-memory `FakeFileSystem`
  from `okio-fakefilesystem`, which means the queue doesn't survive a page reload, or don't create
  the reporter in the browser app.
- **Delivery.** At least once: a batch leaves the queue only after the collector accepts it, so a
  crash between the send and the removal sends it again. A full queue evicts its oldest tenth.
- **Auth failures hold the queue.** The OTLP/HTTP spec drops a batch on any non-retryable status;
  this reporter departs from it on purpose for 401 and 403. Those keep the batch and back off like a
  retryable failure, so a revoked or mistyped token doesn't wipe the queue; the queue's bound still
  limits how much it holds until the token is fixed. The catch: a 403 the collector gives for one
  batch's content, not the token, holds that batch at the front of the queue until eviction pushes
  it out.
- **Blank endpoint.** A build with no endpoint configured gets `NoopAnalytics` (logging through
  `Hatchet`) and a sink that discards. Nothing is written or sent, so debug and fork builds can
  ship without a collector.
- **Consent.** `consent()` is read on every record and before every batch. Turning it off stops
  recording, and the next flush deletes the queue without sending it. If `consent()` throws, that
  event is dropped and the flush neither sends nor clears, then asks again on the next trigger.
- **Resource attributes.** `resourceAttributes` adds app facts to the OTLP resource every event is
  sent under, next to the built-in ones. Use it for low-cardinality-per-launch facts about the build,
  device or session (a session id, platform, OS version, device model, ABI), never personal data.
  The built-in keys win: an attribute whose key is already set is ignored, and the reporter logs one
  warning naming it. The map is read once when the reporter is created, so each queued event keeps
  the launch's attributes even after the next launch starts with different ones.
- **Failures stay inside the reporter.** What the reporter calls into (the HTTP engine, the file
  system, and the app's consent lambda, clock and screen ids) is contained: a failure there, a
  cancellation or an `Error` included, is logged and never thrown to the caller or into the app's
  scope. A failed request is retried with backoff, and so is a cancellation the engine throws while
  the reporter is running. A file-system failure is logged and the queue carries on in memory. A
  throwing consent lambda, clock or screen id drops that one event. The `Hatchet` logger is trusted
  and is not contained.
- **Redaction.** `HttpAnalytics` redacts every free-text attribute. App mappers that write to
  `sink` should pass their own free text through `redact` too.
- **App-supplied strings.** A screen id's `toString()` (an enum's `name`) and the argument of
  `SageAction.InitWithString` are sent, redacted, with screen views and actions. Keep personal
  data out of both.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`; `commonTest`, which uses Ktor's `MockEngine`, okio's
  `FakeFileSystem` and virtual time
- **SAGE/module dependencies:** `:common:analytics`, `:common:appinfo`, `:common:connectivity`,
  `:common:coroutines` (all `api`), `:common:logging`; tests use `:testing:test-support`
- **Libraries:** `ktor-client-core` and `okio` (`api`, both in public signatures),
  `kotlinx-serialization-json` (JSON built with `buildJsonObject`; no compiler plugin)
- **Tests:** the encoder's payload shape, per-build resource grouping with the app's resource
  attributes and built-in collisions, and the severity table; queue
  bound and eviction, order, reload and corrupt lines; the transport's headers and status table,
  `Retry-After`, timeouts and failures; the batcher's triggers, backoff (monotonic, capped
  `Retry-After`), rejection, consent (including mid-flush), overlap, cancellation and bound drops;
  redaction of paths, URLs and surrogate pairs; the config's masked token and attribute-key listing;
  the `Analytics` mapping;
  and the blank-endpoint no-op. Run them with `./gradlew :common:analytics-http:check`.
