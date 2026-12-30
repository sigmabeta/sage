# `:common:audio:output-fake`

> A deterministic audio output with no clock and no I/O, which tests pump by hand.

The test double for `:common:audio:output-api`. Nothing runs on its own: a test calls
`renderFrames(count)` while the output is playing to pull from the renderer and advance
`framesPlayed`, and plays a stream failure with `raiseError(error)`. That makes a consumer's frame accounting exact and repeatable, with no sleeping
until a real device catches up. Add it to a module's test source set, never to its main code.

## Contents

| File | What it is |
| --- | --- |
| `FakeAudioOutput.kt` | `class FakeAudioOutput(renderer, sampleRate, framesPerBurst, performanceMode, sharingMode, latencyMillis, options)`: the `AudioOutput` implementation, plus `renderFrames(frames)`, `underrun(frames)`, `raiseError(error)`, `isStarted`, `isPaused`, `flushCount`, `failure` and `options`. |

## Behaviour to know

- `start()` only flips a flag; `stop()` flips it back. There is no thread and no device. `start()`
  while started (paused included) does nothing; `stop()` ends a pause.
- `renderFrames(frames)` calls the renderer once with a fresh `FloatArray(frames * channelCount)` and
  advances `framesPlayed` by `frames`, the whole window, as a real output does: a short render is
  padded with silence that still plays, so the renderer's return value never shrinks the clock.
  Unless the output is playing (started, not paused, not failed) it does nothing and does not call
  the renderer.
- The frames a short render missed count in `streamFacts.shortfallFrames` at once: the fake neither
  primes nor settles, so unlike on a real output the first renders after a start, a resume or a flush
  count too. `underrun(frames)` plays silence without asking the renderer: it advances
  `framesPlayed` and counts in `streamFacts.underrunFrames`. Both start from `0` on each `start()`, and
  read `0` and `null` while stopped. The fake logs nothing.
- `pause()` and `resume()` flip `isPaused` while started. The fake queues no audio, so `flush()` only
  counts itself in `flushCount` while started.
- `raiseError(error)` while started records `failure`, stops pumping and calls the error listener
  once on the calling thread; later errors on the same stream are ignored, as a real output reports
  one per failed stream. `stop()` and `start()` clear it. The listener may call `stop()` and
  `start()` from inside the callback.
- `renderFrames` runs the renderer on the caller's thread, so an exception it throws reaches the
  test with the clock unchanged; the real outputs catch and log it on their render thread instead.
- `framesPlayed` starts at `0`, never moves backwards, and a restart continues from where it
  stopped.
- Apart from those counts, `streamFacts` reports what the constructor was given; the defaults are 44 100 Hz, a 128-frame
  burst, `AudioPerformanceMode.None`, `AudioSharingMode.Unspecified`, no latency and one channel.
  `options` (default `AudioStreamOptions()`) set the channel count, and a performance or sharing mode
  it requests is reported as granted in place of the constructor's. The rest of `options` is only
  kept, so a test can assert what a consumer asked for.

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
output.renderFrames(128)                    // 256

output.pause()
output.renderFrames(128)                    // paused: still 256
output.resume()

output.stop()
output.renderFrames(128)                    // stopped: still 256
output.start()

output.raiseError(AudioOutputError(AudioOutputError.Kind.Disconnected, "unplugged"))
output.renderFrames(128)                    // failed: still 256 until stop() and start()
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android, JVM, JS
- **Source sets:** `commonMain` (the fake), `commonTest` (the contract test)
- **SAGE dependencies:** `:common:audio:output-api` (`api`)
- **Tests:** `FakeAudioOutputTest` pins the external behaviour of the contract — the zero clock
  before start, a 128-frame pump, the buffer the renderer receives, the frozen clock after stop,
  repeated pumps, a restart, a short render advancing by the whole window, a return value that
  never shrinks the clock, and the stream facts it was built with; then the mono and stereo
  (interleaved) buffers, requested modes reported as granted, the silence counts, pause and resume, flush, and a raised
  error reaching the listener once, stopping pumps until a restart, and letting the listener restart.
