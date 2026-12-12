# `:common:analytics-http`

> An `Analytics` reporter that ships telemetry to an OpenTelemetry collector as OTLP/HTTP JSON logs, through a bounded on-disk queue.

`AnalyticsHttpReporter` turns SAGE's `Analytics` calls, plus any app-specific `TelemetryEvent`s, into
OTLP `LogRecord`s and POSTs them to an OpenTelemetry collector's logs endpoint (`{"resourceLogs":[...]}`
with `Content-Type: application/json` and a bearer token). Events wait in a bounded JSON-lines queue
file, so they survive a restart and an offline spell. A batcher flushes the queue on launch, on an
interval and when the network comes online, and backs off exponentially after a failure. Only type
names and redacted text are sent: paths are cut to their file name, free text is capped, and nothing
is recorded or sent without consent. Everything is `commonMain`: the app supplies the Ktor engine and
the okio file system.

## Contents

| File | What it is |
| --- | --- |
| `AnalyticsHttpReporter.kt` | `class AnalyticsHttpReporter` with `analytics: Analytics`, `sink: TelemetrySink` and `start()`, built by `AnalyticsHttpReporter.create(config, httpClient, fileSystem, queuePath, scope, dispatchers, hatchet, networkStatusProvider = null, clock = Clock.System)`. Construction does no I/O; `start()` begins the triggers. A blank endpoint yields a `NoopAnalytics` and a discarding sink, with no file and no request. |
| `AnalyticsHttpConfig.kt` | `data class AnalyticsHttpConfig`: endpoint, token, install id, service name, `AppInfo`, the `consent` provider, and the queue bound (500), batch size (100), flush interval (60 s) and backoff (30 s doubling to 1 h). |
| `TelemetryEvent.kt` | `data class TelemetryEvent(name, severity, attributes, timestamp?)`: one record before encoding. A null timestamp is stamped when recorded. |
| `TelemetryValue.kt` | `sealed interface TelemetryValue`: `Text`, `Integer`, `Decimal`, `Flag`, one per OTLP `AnyValue` kind. |
| `TelemetrySeverity.kt` | `enum TelemetrySeverity` (`TRACE` … `FATAL`) with its OTLP `severityNumber`. |
| `TelemetrySink.kt` | `interface TelemetrySink { fun record(event) }`: non-suspending and never throws. App-side mappers write into it. |
| `Redaction.kt` | `redactPaths(text)` (Unix, Windows and `file://` paths → file name), `capLength(text, max)` (truncates with `…`) and `redact(text, max = 256)`, which does both. |
| `HttpAnalytics.kt` | *internal*. Maps the five `Analytics` calls onto `sage.*` events (`sage.screen_view`, `sage.action`, `sage.event`, `sage.auto_refresh`, `sage.error`), using class simple names and redacted text only. |
| `OtlpJsonEncoder.kt` | *internal*. Encodes a `LogRecord` (`timeUnixNano` as a decimal string, severity, `body`, `event.name` and typed attributes) and the request envelope. The resource carries `service.name`, `service.version`, `service.instance.id`, `deployment.environment`, `sage.version_code` and `sage.build_branch`. The scope is `net.sigmabeta.sage.analytics.http`. |
| `TelemetryQueue.kt` | *internal*. The bounded FIFO on an okio `FileSystem`, one record per line. Past the bound it drops the oldest record. It reloads after a restart, skips corrupt lines, and rewrites through a temp file and `atomicMove`. |
| `OtlpHttpTransport.kt` | *internal*. Sends one POST and maps the outcome: 2xx → `Sent`; 408, 429, 5xx, other statuses and any failure → `Retry(afterMs)`, with `Retry-After` read by `parseRetryAfterMs`; other 4xx → `Rejected` (the batch is dropped). |
| `TelemetryBatcher.kt` | *internal*. Runs the flush triggers and backoff, confined to one dispatcher. Flushes never overlap, and with consent off a flush clears the queue. |

## Why depend on this module

Depend on `:common:analytics-http` in the app graph when the app should report usage and errors to
an OpenTelemetry collector it runs. Feature code keeps depending on `:common:analytics` and the
`Analytics` interface; only the composition root sees this module. Use `sink` for app-specific
telemetry that isn't an `Analytics` call.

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
- **Blank endpoint.** A build with no endpoint configured gets `NoopAnalytics` (logging through
  `Hatchet`) and a sink that discards. Nothing is written or sent, so debug and fork builds can
  ship without a collector.
- **Consent.** `consent()` is read on every record and every flush. Turning it off stops recording,
  and the next flush deletes the queue without sending it.
- **Redaction.** `HttpAnalytics` redacts every free-text attribute. App mappers that write to
  `sink` should pass their own free text through `redact` too.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`; `commonTest`, which uses Ktor's `MockEngine`, okio's
  `FakeFileSystem` and virtual time
- **SAGE/module dependencies:** `:common:analytics`, `:common:appinfo`, `:common:connectivity`,
  `:common:coroutines` (all `api`), `:common:logging`; tests use `:testing:test-support`
- **Libraries:** `ktor-client-core` and `okio` (`api`, both in public signatures),
  `kotlinx-serialization-json` (JSON built with `buildJsonObject`; no compiler plugin)
- **Tests:** the encoder's payload shape and the severity table; queue bound, order, reload and
  corrupt lines; the transport's headers and status table, `Retry-After` and failures; the batcher's
  triggers, backoff, rejection, consent, overlap and bound drops; redaction; the `Analytics`
  mapping; and the blank-endpoint no-op. Run them with `./gradlew :common:analytics-http:check`.
