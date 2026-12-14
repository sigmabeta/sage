# `:common:audio:output:api`

> The pull-based audio-output contract: a render callback, the output interface, and its stream facts.

A leaf module of interfaces and value types. Nothing here opens a device: an app binds `AudioOutput`
to the implementation its target provides, and a test binds it to `:common:audio:output:fake`. The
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

- **The fill contract.** `AudioRenderer.render` must fill exactly `buffer[0 until frames]` with
  samples in `[-1.0, 1.0]` and return `frames`. A source that runs dry may fill fewer and return the
  number it wrote: the output plays silence for the rest of that render window and advances its clock
  by the frames written. A return value outside `0..frames` is clamped.
- **The clock.** `framesPlayed` is `0` before the first `start`, advances only as frames are played,
  and never moves backwards. `stop()` freezes it; a later `start` continues from where it stopped.
  Frames rendered but never played (for example those flushed by `stop`) do not advance it.
- **The facts are mostly fixed.** Performance mode, sharing mode and burst size are fixed when the
  output is built, or, where the platform negotiates them (Android), become what it granted once
  `start` has opened the stream. `latencyMillis` may be `null` until `start` has opened the platform stream.
- **Ownership.** `start` renders on the output's own thread and never blocks the caller; `stop` is
  safe when not started and safe to repeat.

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

- **Plugin:** `sage.kmp`
- **Targets:** Android, JVM
- **Source sets:** `commonMain`; no tests of its own
- **SAGE dependencies:** none (leaf)
