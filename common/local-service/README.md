# `:common:local-service`

> The client half of a local service's contract: where the service is, which API version it speaks, how its
> errors and dial failures read, and its server-sent event stream.

A plain-JVM module that keeps the Android API check on, so an Android app can carry a client that reaches its
service over the network. The service half (a version-header plugin and event-stream writers) is
`:common:local-service-server`. Route tables, request and response types, build-skew rules and reconnection
policy stay in the app.

## Why depend on it

A CLI that talks to its own long-running service over a Unix socket (and perhaps over the network) needs the same
dozen details every time: refuse a service of another API version before reading anything, tell "nothing is
running" from a real error, decode the error document, and read a live event stream line by line.

## Endpoint and contract

```kotlin
val contract = ApiContract(versionHeader = "My-App-Api-Version", version = "1", peer = "the service")
val endpoint: ServiceEndpoint = ServiceEndpoint.Local("/run/user/1/my-app.sock")
// or ServiceEndpoint.Remote("http://host:8080", token)   — toString() leaves the token out
```

With Ktor (the app picks the engine; CIO has the Unix-socket connector):

```kotlin
val response = try {
    client.get { target(endpoint, "/v1/status") }  // Unix socket, or bearer token for Remote
} catch (e: IOException) {
    throw mapDialError(endpoint, e)                // NothingListeningError when nothing is listening
}
response.requireApiVersion(contract)               // ApiVersionError before the body is read
if (!response.status.isSuccess()) throw ServiceResponseError(decodeErrorBody(response.bodyAsText(), response.status.value))
```

- `ApiContract.check(value)` throws `ApiVersionError` (`the service speaks API version 2; this program speaks
  version 1`) unless the header is the expected version.
- `isNothingListening(error)` is true for a refused connection, a missing socket file, an unresolvable host or the
  matching `strerror` text anywhere in the cause chain; `mapDialError` turns that into `NothingListeningError(where)`.
- `decodeErrorBody(body, status)` reads `{"code": …, "message": …}` and keeps the whole object in `fields` for the
  app's extra keys. Anything else is code 1 with the trimmed body as message.
- `ServiceEndpoint.Remote.dialableHost(url)` accepts only a bare `http://host[:port]` with no port or a port
  from 1 to 65535.

## Event streams

```kotlin
HttpEventStream.open(
    endpoint,
    EventStreamRequest(
        "/v1/events",
        contract,
        headers = mapOf("User-Agent" to "my-app/1.0"),
        readTimeout = 30.seconds.toJavaDuration(),
        connectTimeout = 5.seconds.toJavaDuration(),
    ),
).use { stream ->
    while (true) {
        val event = stream.next() ?: break         // null when the service ends the stream
        handle(event.name, event.payload)
    }
}
```

`HttpEventStream` speaks HTTP/1.1 over a plain socket, so a long-lived stream is read as it arrives (chunked or
not) and a network stream can time out on silence; `close()` from another thread unblocks `next()`. A remote dial
waits at most `EventStreamRequest.connectTimeout` (default `EventStreamRequest.DEFAULT_CONNECT_TIMEOUT`, 10 seconds;
it must be from 1 to `Int.MAX_VALUE` milliseconds) and its failure goes through the same dial-error mapping as any
other, so an unreachable host cannot hold the caller. It checks the status (a non-200 becomes
`EventStreamRequest.responseError`, `ServiceResponseError` by default) and then the version. Unix sockets are Java
16 API, which Android lacks, so it reaches them reflectively; on a runtime without them a local dial fails with an
`IOException` saying so.

`SseFrameParser` is the frame assembler on its own: `event:` names a frame, `data:` lines join with `\n`, a blank
line ends it, comments and other fields are skipped, a trailing CR and one leading space are dropped. A frame
without a name is `message` (the SSE specification's default) unless the parser is given another default; pass
`""` to keep it empty. `SseFrames.frame(name, payload)` and `SseFrames.KEEPALIVE` write frames it reads back.

## Module facts

- **Plugin:** `sage.jvm` (Android API check on)
- **Targets:** JVM
- **Source sets:** `main`, `test`
- **Dependencies:** `ktor-client-core` (`api`: the request and response helpers extend its types; no engine),
  `kotlinx-serialization-json` (`api`: `ErrorBody.fields`); tests use JUnit 4, `ktor-client-mock` and coroutines
- **Tests:** frame parsing rules and both default names, frame writing round trips, the version check and its
  wording, Ktor targeting for both endpoints, dial-failure classification, error-document decoding, endpoint
  naming and dialable hosts, and the event stream end to end over a real Unix socket and loopback TCP (plain and
  chunked bodies, bearer token, connect timeout and its dial-error mapping, read timeout, close from another
  thread, error statuses, wrong version, nothing listening)
