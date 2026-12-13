# `:common:server-metrics`

> Prometheus metrics for a SAGE server: one install call adds the HTTP and JVM meters, a typed
> facade records domain metrics, and a listener of its own serves the exposition.

A plain-JVM module. It depends on `:common:server-support` for the environment reader and the
loopback check, and on Ktor's server and Micrometer, so an app that wants neither does not inherit
them.

## Install

```kotlin
val metrics = SageMetrics("my-app")   // reads SAGE_METRICS_PORT and SAGE_METRICS_BIND_HOST
metrics.install(application)          // Ktor's Micrometer plugin, on the app's own Application
metrics.start()                       // GET /metrics, on a Netty engine of its own
Runtime.getRuntime().addShutdownHook(Thread { metrics.stop() })
```

`my-app` is the value of the `app` label on every series. The registry's tags and filters are set when
`SageMetrics` is built, so facade meters registered before `install` are fine. Install before the app
registers meters of its own where you can, all the same: the plugin adds a distribution filter at
install, and Micrometer warns when meters already exist by then.

`install` adds:

- `http.server.requests` recorded per request, exposed as `http_server_requests_seconds*`, with a
  percentile histogram, so Prometheus can compute p50/p95/p99 from the buckets. Its labels are exactly
  `app`, `method`, `route`, `status` and `throwable`, where `route` is Ktor's route template
  (`/items/{id}`, never `/items/42`). Ktor's `address` tag is dropped: it describes the request's
  authority rather than the route, and a `Host` header can vary it.
- JVM memory, garbage collection, threads, class loading and buffer-pool meters, the processor and
  system meters, `process_uptime_seconds` (which carries `process_start_time_seconds`) and the file
  descriptor counts.

`start` serves `GET /metrics` from a second Netty engine. Scraping therefore never waits on app work:
the app's event loop and the metrics listener do not share a queue. `metricsRoute(metrics)` mounts the
same route on any `Application`, which is also how a test reads it inside `testApplication`.

## Configuration

| Variable | Default | Meaning |
| --- | --- | --- |
| `SAGE_METRICS_PORT` | `9464` | Port for `GET /metrics`. `off`, in any case, disables the listener so nothing binds. |
| `SAGE_METRICS_BIND_HOST` | `127.0.0.1` | Interface to bind. Anything but loopback exposes the endpoint to the network. |

The names and defaults are shared by every SAGE app, so deployment documentation and scrape
configuration copy across unchanged. Both are read through `EnvReader`; a value that is not a port
falls back to the default, and `MetricsConfig.fromEnv(EnvReader.of(map))` is what tests use.

A bind host that `isLoopbackHost` rejects logs a warning at start: anyone who can reach the port can
read every series. With `SAGE_METRICS_PORT=off`, `start` and `stop` are no-ops.

## The facade

```kotlin
val resolves = metrics.counter("resolve_requests", mapOf("result" to "hit"))
resolves.increment()

val timer = metrics.timer("resolve_seconds", mapOf("provider" to "igdb"))
timer.record(120.milliseconds)
val answer = timer.time { fetchAnswer() }        // a suspend block, recorded even when it throws

metrics.gauge("cache_entries", mapOf("cache" to "covers")) { cache.size.toDouble() }
```

- **Any thread.** A route, a background coroutine and an OkHttp interceptor can share one instance.
- **Gauges read at scrape time.** The supplier must be cheap, non-blocking and must not throw: it
  runs on the scraping thread, and a slow one delays or breaks the scrape. The facade holds a strong
  reference to it, so a lambda literal is enough.
- **Timer names carry the unit.** A timer records seconds, so pass a name ending `_seconds`.
- **Timers publish a percentile histogram.** Every facade timer exposes `_bucket` series, so
  Prometheus computes p50/p95/p99 itself; labels multiply those bucket series, so keep a timer's
  labels few.
- **No registry.** Micrometer types never appear in the facade; meters come from these three methods.
- Hold a counter or timer handle rather than looking it up per call — the lookup is cheap, a field
  is clearer.

## Naming and labels

Names are snake_case, counters end `_total`, and the unit is part of the name (`_seconds`, `_bytes`).
The facade appends what the exposition needs, so the name the app passes is not always the name
Prometheus shows:

| App passes | Exposition shows |
| --- | --- |
| `resolve_requests` (counter) | `resolve_requests_total` |
| `resolve_seconds` (timer) | `resolve_seconds_count`, `resolve_seconds_sum`, buckets |
| `cache_entries` (gauge) | `cache_entries` |
| `http.server.requests` (installed) | `http_server_requests_seconds` and its buckets |

Labels are bounded enumerations: `result="hit"`, `provider="igdb"`, `status="error"`. Never a name,
id, path, URL or query string — each distinct value is a series, and an unbounded label is how a
metrics endpoint takes down the scrape. `app` is reserved and set for the whole registry.

The facade rejects a name or label key that is not snake_case with `IllegalArgumentException`, at the
call site rather than at scrape time.

## Container deployment

In a container, the listener cannot bind the host's loopback, so set the bind host to every interface
and publish the port on the host's loopback only:

```sh
docker run --env SAGE_METRICS_BIND_HOST=0.0.0.0 --publish 127.0.0.1:9464:9464 my-app
```

Never route `/metrics` through a public ingress or publish it on `0.0.0.0` on the host: the
exposition names internal routes, pools and caches. Prometheus should scrape from the host or a
sidecar on the same loopback.

## Checks

`./gradlew :common:server-metrics:check`. The tests mount `metricsRoute` and the plugin in Ktor's
`testApplication`, and assert the exposition text: a parameterised route is labelled with its
template and not its path, every sample carries the app tag, the facade's counter, timer and gauge
appear with their labels and suffixes, the JVM and process meters are bound, `off` opens no port, and
a malformed name or label key is rejected.

## Module facts

- **Plugin:** `sage.jvm`; opted out of its Android API check (`sageJvm { androidApiCheck = false }`), since no
  Android code depends on a server's metrics
- **Targets:** JVM only (Ktor's server)
- **Source sets:** `main`, `test`
- **Dependencies:** `ktor-server-core` (`api`: `Application` is in public signatures) and
  `:common:server-support` (`api`: `MetricsConfig.fromEnv` takes its `EnvReader`); `ktor-server-netty`,
  `ktor-server-metrics-micrometer`, `micrometer-core` and `micrometer-registry-prometheus` (the
  exposition listener and every meter); the SLF4J API for the exposed-bind warning. Tests use
  `ktor-server-test-host` and JUnit 4.
