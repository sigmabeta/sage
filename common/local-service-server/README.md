# `:common:local-service-server`

> The service half of `:common:local-service`: stamp the API version on every response and write server-sent
> event streams the client half reads back.

A plain-JVM, server-only module on Ktor's server core. It brings no engine and no routes; the app picks the engine
and binds the socket.

## Why depend on it

The version header has to be on every answer, errors and unknown routes included, or a client cannot refuse an
incompatible service before misreading it. Event frames have to match the client's parser exactly.

## Using it

```kotlin
val contract = ApiContract(versionHeader = "My-App-Api-Version")

embeddedServer(CIO, configure = { unixConnector(socket) }) {   // engine and connector are the app's
    install(ApiVersionHeader) { this.contract = contract }
    routing {
        get("/v1/events") {
            call.respondEventStream {
                writeSseFrame("hello", helloJson)
                while (subscriber.isOpen) {
                    val next = subscriber.await(heartbeat)
                    if (next == null) writeKeepalive() else writeSseFrame(next.name, next.payload)
                }
            }
        }
    }
}.start(wait = false)
```

- `ApiVersionHeader` appends the contract's header and version to every response. Installing it without a
  contract fails at start.
- `respondEventStream` answers `text/event-stream` with `Cache-Control: no-cache`; `writeSseFrame` and
  `writeKeepalive` write `SseFrames` text and flush, so each frame reaches the client at once. A write to a client
  that has gone away throws, which is how the stream notices.

## Module facts

- **Plugin:** `sage.jvm`, with the Android API check off (server only)
- **Targets:** JVM
- **Source sets:** `main`, `test`
- **Dependencies:** `:common:local-service` (`api`: the contract and frame format) and `ktor-server-core` (`api`);
  tests use JUnit 4 and `ktor-server-test-host`
- **Tests:** the header on a routed answer and on a 404, a missing contract, and an event stream's content type,
  cache header and frames read back through the client parser
