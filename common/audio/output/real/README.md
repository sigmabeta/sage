# `:common:audio:output:real`

> The desktop audio output: a `SourceDataLine` fed by a dedicated render thread.

The production implementation of `:common:audio:output:api` for the JVM target. It opens the line at
the requested sample rate as mono signed 16-bit little-endian PCM, pulls mono floats from the
renderer on its own thread, converts them to PCM and writes them to the line.

The Android half lands separately and is not in this module yet: `:common:audio:output:real`
currently provides the desktop implementation only, and its `commonMain` is empty so an Android
implementation can be added as `androidMain` without reshaping the module.

## Contents

| Type | Source set | What it is |
| --- | --- | --- |
| `DesktopAudioOutput` | `jvmMain` | `class DesktopAudioOutput(sampleRate: Int, renderer: AudioRenderer, framesPerBurst: Int = 512)`: the `AudioOutput` over `javax.sound.sampled.SourceDataLine`. |

## Behaviour to know

- **Threading.** `start()` opens and starts the line, then hands rendering to a daemon thread named
  `sage-audio-output`. `stop()` stops the line (which unblocks a `write` in progress), joins that
  thread with a bounded timeout, then flushes and closes the line. Neither call renders on the
  caller's thread.
- **The clock.** `framesPlayed` is the line's own long frame position plus the frames played by
  earlier lines: frames the device played, not frames written into its buffer. It is frozen when the
  line closes and a restart continues from there.
- **Latency.** The line has no latency getter, so `streamFacts.latencyMillis` is the line buffer's
  duration, in milliseconds, and is `null` until `start()` has opened the line.
- **Facts.** Performance mode `None`, sharing mode `Shared`, burst size the constructor's
  `framesPerBurst`.
- **No device.** `start()` throws `javax.sound.sampled.LineUnavailableException` when the platform
  cannot open a line, and `IllegalArgumentException` when it does not support the format. `stop()`
  is safe to call afterwards.

## Using it

```kotlin
val output = DesktopAudioOutput(
    sampleRate = 44_100,
    renderer = { buffer, frames ->
        buffer.fill(0f, 0, frames)          // fill exactly `frames` mono floats
        frames
    },
)

output.start()
// ... read output.framesPlayed as the audio clock
output.stop()
```

## Module facts

- **Plugin:** `sage.kmp`
- **Targets:** Android, JVM; the implementation is in `jvmMain`, so Android has none yet
- **Source sets:** `commonMain` (empty), `jvmMain` (the implementation), `jvmTest` (the smoke test)
- **SAGE dependencies:** `:common:audio:output:api` (`api`)
- **Tests:** `DesktopAudioOutputTest` renders a short 440 Hz tone, waits on a bounded deadline for
  `framesPlayed` to advance and stops. With no audio line available it prints why and passes.
