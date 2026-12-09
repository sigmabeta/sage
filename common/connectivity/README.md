# `:common:connectivity`

> Network-status types and request exceptions — SAGE's view of whether the device (and the API) is reachable.

The shared contract for observing connectivity: a `NetworkStatus` enum, a
`NetworkStatusProvider` that exposes it as a `StateFlow` and can probe the API,
an `HttpException`, and a `NetworkUnavailableException` thrown when a request can't proceed. The status types are shared; the
state machine is a reusable base class, and the platform providers live elsewhere and are wired
via DI. `NetworkUnavailableException` touches `java.io.IOException`, so it lives in
`jvmSharedMain` (`src/main/java`) and is Android+JVM only; the status types and
`HttpException` are `commonMain`.

## Contents

| File | What it is |
| --- | --- |
| `NetworkStatus.kt` | `enum NetworkStatus`: `OFFLINE`, `ONLINE_NO_INTERNET`, `ONLINE`, `ONLINE_API_UNREACHABLE`, plus the `NetworkStatus.allowsApiRequests` extension (true only for `ONLINE`). |
| `NetworkStatusProvider.kt` | `interface NetworkStatusProvider`: a `StateFlow<NetworkStatus> status` and `suspend fun checkApiAvailability()`. |
| `ProbingNetworkStatusProvider.kt` | `abstract class ProbingNetworkStatusProvider(initial, hatchet, scope, apiProbe, isProbeFailure)`: the state machine, in `commonMain`. A subclass reports the platform's signal through `setStatus`; going `ONLINE` runs the injected probe on the injected scope (never two at once), a failed probe demotes to `ONLINE_API_UNREACHABLE`, a success promotes back, and losing the network cancels a probe in flight. The initial status is a parameter and construction never probes; call `launchProbe()` for a first probe. A probe exception counts as a failure only if `isProbeFailure` accepts it; anything else, and cancellation always, propagates. |
| `HttpException.kt` | `expect class HttpException(code, message, retryAfterMs)` — a non-2xx response, throwable and catchable from common code. `retryAfterMs` carries the response's `Retry-After` hint (null when absent); the third parameter defaults to null, so existing two-argument calls are unchanged. On Android and JVM the actual (`src/main/java`, `jvmSharedMain`) extends `IOException`, keeping the same fully-qualified name and constructor; the JS actual extends `Exception`. No HTTP client dependency. |
| `RetryAfter.kt` | `fun parseRetryAfterMs(value: String?): Long?` — turns a `Retry-After` header value into a delay in milliseconds: whole non-negative seconds only, with HTTP-dates, blanks and anything else unparseable (or overflowing) returning null. |
| `NetworkUnavailableException.kt` | `IOException` carrying the `NetworkStatus` that blocked the request. (`jvmSharedMain`) |

## Why depend on this module

Depend on `:common:connectivity` when code must gate work on connectivity —
deciding whether to make an API call, surfacing offline state in the UI, or
classifying request failures. The app wires a concrete `NetworkStatusProvider` via DI.

## Using it

```kotlin
class Fetcher(private val network: NetworkStatusProvider) {
    suspend fun fetch(): Result {
        val status = network.status.value
        if (!status.allowsApiRequests) {
            throw NetworkUnavailableException(status, "no usable network")
        }
        // ... perform request; on non-2xx throw HttpException(code, body)
    }
}
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS when built with `-Psage.js` (never in local checks)
- **Source sets:** `commonMain` (status types, the probing state machine, `HttpException` expect) + `src/main/java` (`jvmSharedMain`, `IOException` actual and `NetworkUnavailableException`) + `jsMain`; `commonTest`, `jvmSharedTest`
- **SAGE/module dependencies:** `:common:coroutines`, `:common:logging` (both `api`); tests use `:testing:test-support`
