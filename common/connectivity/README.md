# `:common:connectivity`

> Network-status types and request exceptions — SAGE's view of whether the device (and the API) is reachable.

The shared contract for observing connectivity: a `NetworkStatus` enum, a
`NetworkStatusProvider` that exposes it as a `StateFlow` and can probe the API,
an `HttpException`, and a `NetworkUnavailableException` thrown when a request can't proceed. It's an
`:api`-style module — the provider implementation lives elsewhere and is wired
via DI. `NetworkUnavailableException` touches `java.io.IOException`, so it lives in
`jvmSharedMain` (`src/main/java`) and is Android+JVM only; the status types and
`HttpException` are `commonMain`.

## Contents

| File | What it is |
| --- | --- |
| `NetworkStatus.kt` | `enum NetworkStatus`: `OFFLINE`, `ONLINE_NO_INTERNET`, `ONLINE`, `ONLINE_API_UNREACHABLE`, plus the `NetworkStatus.allowsApiRequests` extension (true only for `ONLINE`). |
| `NetworkStatusProvider.kt` | `interface NetworkStatusProvider`: a `StateFlow<NetworkStatus> status` and `suspend fun checkApiAvailability()`. |
| `HttpException.kt` | `expect class HttpException(code, message)` — a non-2xx response, throwable and catchable from common code. On Android and JVM the actual (`src/main/java`, `jvmSharedMain`) extends `IOException`, keeping the same fully-qualified name and constructor; the JS actual extends `Exception`. No HTTP client dependency. |
| `NetworkUnavailableException.kt` | `IOException` carrying the `NetworkStatus` that blocked the request. (`jvmSharedMain`) |

## Why depend on this module

Depend on `:common:connectivity` when code must gate work on connectivity —
deciding whether to make an API call, surfacing offline state in the UI, or
classifying request failures. Depend on this `:api` module for the types; the
app wires a concrete `NetworkStatusProvider` via DI.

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

- **Plugin:** `sage.kmp`
- **Targets:** Android + JVM + JS (JS actual is not compiled in local checks)
- **Source set:** `commonMain` (status types, `HttpException` expect) + `src/main/java` (`jvmSharedMain`, `IOException` actual and `NetworkUnavailableException`) + `jsMain`
- **SAGE/module dependencies:** `:common:coroutines`
