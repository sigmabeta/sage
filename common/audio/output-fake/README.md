# `:common:audio:output-fake`

> A deterministic audio output with no clock and no I/O, which tests pump by hand.

The test double for `:common:audio:output-api`. Nothing runs on its own: a test calls
`renderFrames(count)` while the output is started to pull from the renderer and advance
`framesPlayed`. That makes a consumer's frame accounting exact and repeatable, with no sleeping
until a real device catches up. Add it to a module's test source set, never to its main code.

## Contents

| File | What it is |
| --- | --- |
| `FakeAudioOutput.kt` | `class FakeAudioOutput(renderer, sampleRate, framesPerBurst, performanceMode, sharingMode, latencyMillis)`: the `AudioOutput` implementation, plus `renderFrames(frames)` and `isStarted`. |

## Behaviour to know

- `start()` only flips a flag; `stop()` flips it back. There is no thread and no device.
- `renderFrames(frames)` calls the renderer once with a fresh `FloatArray(frames)` and advances
  `framesPlayed` by `frames`, the whole window, as a real output does: a short render is padded
  with silence that still plays, so the renderer's return value never shrinks the clock. While
  stopped it does nothing and does not call the renderer.
- `renderFrames` runs the renderer on the caller's thread, so an exception it throws reaches the
  test with the clock unchanged; the real outputs catch and log it on their render thread instead.
- `framesPlayed` starts at `0`, never moves backwards, and a restart continues from where it
  stopped.
- `streamFacts` reports exactly what the constructor was given; the defaults are 44 100 Hz, a
  128-frame burst, `AudioPerformanceMode.None`, `AudioSharingMode.Unspecified` and no latency.

## Using it

```kotlin
val renderer = AudioRenderer { buffer, frames ->
    buffer.fill(0.25f, 0, frames)
    frames
}
val output = FakeAudioOutput(renderer)

output.start()
output.renderFrames(128)
assertEquals(128L, output.framesPlayed)

output.stop()
output.renderFrames(128)                    // frozen: still 128
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android, JVM, JS
- **Source sets:** `commonMain` (the fake), `commonTest` (the contract test)
- **SAGE dependencies:** `:common:audio:output-api` (`api`)
- **Tests:** `FakeAudioOutputTest` pins the external behaviour of the contract — the zero clock
  before start, a 128-frame pump, the buffer the renderer receives, the frozen clock after stop,
  repeated pumps, a restart, a short render advancing by the whole window, a return value that
  never shrinks the clock, and the stream facts it was built with.
