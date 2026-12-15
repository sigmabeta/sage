# `:common:audio:output-api`

> The pull-based audio-output contract: a render callback, the output interface, and its stream facts.

A leaf module of interfaces and value types. Nothing here opens a device: an app binds `AudioOutput`
to the implementation its target provides, and a test binds it to `:common:audio:output-fake`. The
contract stays free of Android and `javax.sound` types, so every target compiles it unchanged.

## Contents

| File | What it is |
| --- | --- |
| `AudioRenderer.kt` | `fun interface AudioRenderer`: `render(buffer: FloatArray, frames: Int): Int` — the pull callback an output calls for the next chunk of mono frames. |
| `AudioOutput.kt` | `interface AudioOutput`: `sampleRate`, `framesPlayed` (the audio clock), `streamFacts`, `start()` and `stop()`. |
| `AudioStreamFacts.kt` | `data class AudioStreamFacts`: performance mode, sharing mode, frames per burst, and the reported latency in milliseconds (nullable). |
| `AudioPerformanceMode.kt` | `enum AudioPerformanceMode`: `LowLatency`, `None`. |
| `AudioSharingMode.kt` | `enum AudioSharingMode`: `Exclusive`, `Shared`, `Unspecified`. |

## Behaviour to know

- **The fill contract.** `AudioRenderer.render` is asked for at most `streamFacts.framesPerBurst`
  frames per call, sometimes fewer. It fills `buffer[0 until frames]` with samples in `[-1.0, 1.0]`
  and returns `frames`. A source that runs dry may fill fewer and return the number it wrote: the
  output pads the rest of that render window with silence and plays the whole window. A return value
  outside `0..frames` is clamped.
- **The clock.** `framesPlayed` is the frames the stream has consumed (played), counted in whole
  render windows: padding silence after a short render and underrun silence count, because the device
  played them. On a real output it comes from the platform's playback position. It is `0` before the
  first `start`, advances only as frames are played, and never moves backwards. `stop()` freezes it;
  a later `start` continues from where it stopped. Frames rendered but never played (for example
  those flushed by `stop`) do not advance it. Subtracting `streamFacts.latencyMillis` (as frames)
  approximates what is audible now.
- **The facts are mostly fixed.** Performance mode, sharing mode and burst size are fixed when the
  output is built, or, where the platform negotiates them (Android), become what it granted once
  `start` has opened the stream. `latencyMillis` may be `null` until `start` has opened the platform stream.
- **Ownership.** `start` renders on the output's own thread and never blocks the caller beyond
  opening the stream; `stop` is safe when not started and safe to repeat.
- **Failures.** `start` throws `IllegalStateException` on every target when the stream cannot open
  or start, with the platform's exception as the cause.
- **One render thread.** The renderer is never called from two threads at once. A `start` that
  would overlap a render thread left running by an earlier abandoned `start` or a slow `stop` waits
  for it, bounded, and throws `IllegalStateException` if it is still running.
- **Renderer exceptions.** An exception from `render` after `start` has returned is caught and logged
  on the render thread; the output stops feeding and the stream winds down, so the clock stops.
  Nothing reaches the thread's uncaught-exception handler. Recover with `stop()` and `start()`.

## Using it

```kotlin
val output: AudioOutput = anAppSuppliedOutput

output.start()
try {
    val clock = output.framesPlayed          // frames the device has played
    val chunk = output.streamFacts.framesPerBurst
    // ... size a resampler or a progress readout from `clock` and `chunk`
} finally {
    output.stop()
}
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android, JVM, JS
- **Source sets:** `commonMain`; no tests of its own
- **SAGE dependencies:** none (leaf)
