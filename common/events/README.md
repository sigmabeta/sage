# `:common:events`

> The real `EventDispatcher` — fans `SageEvent`s out to analytics and registered sinks.

The concrete implementation of `EventDispatcher` (declared in `:common:appcomm`).
Every `SageEvent` it receives is logged to `Analytics` and forwarded to any
`EventSink`s that have registered. This is the `:real` half of the events seam: the
interface lives in `:common:appcomm`, the wiring is supplied here.

## Contents

| File | What it is |
| --- | --- |
| `EventDispatcherReal.kt` | `EventDispatcher` impl. `sendEvent` logs the event via `Analytics` then forwards it to each registered `EventSink`. Thread-safe: the sinks are an immutable set swapped atomically, and a send delivers to its snapshot outside any lock. |

## Why depend on this module

Depend on `:common:events` only where the app graph is wired — it's the binding
that satisfies the `EventDispatcher` interface. Everything else should depend on
`:common:appcomm` for the `EventDispatcher`/`EventSink`/`SageEvent` types and stay
ignorant of this implementation. `EventDispatcherReal` requires an `Analytics`
(from `:common:analytics`), so it sits below the analytics layer in the graph.

## Using it

```kotlin
val dispatcher: EventDispatcher = EventDispatcherReal(analytics)

// Components that want to observe events register a sink:
dispatcher.addEventSink(mySink)

// Anything can publish; analytics + every sink receive it:
dispatcher.sendEvent(SomeSageEvent)
```

## Threading

`sendEvent`, `addEventSink` and `removeEventSink` may be called from any thread. Sinks run
on the sending thread, in registration order, and may add or remove sinks (themselves
included) while handling an event. A change applies to sends that start after it returns:
a sink removed during a delivery may still get the event in flight, but nothing sent after
`removeEventSink` returns.

## Tests

- `EventDispatcherRealTest` (commonTest): fan-out, removal of another sink or of itself
  during delivery, a sink added during delivery, duplicate registration.
- `EventDispatcherRealConcurrencyTest` (jvmSharedTest): sender threads racing threads that
  register and unregister sinks; no exception, and every sink receives every event sent
  while it was registered.

## Module facts

- **Plugin:** `sage.kmp`
- **Targets:** Android + JVM
- **Source set:** `commonMain` (deps declared on the `jvmSharedMain` source set); tests in
  `commonTest` and `jvmSharedTest`
- **SAGE/module dependencies:** `:common:analytics`, `:common:appcomm`
