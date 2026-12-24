# `:common:audio:gain`

> Keyed gain stages whose product is the target, an anti-click ramp and an output clamp for mono float, interleaved float and signed 16-bit PCM frames.

A leaf module with no dependencies. A `GainProcessor` holds a registry of named scales, fades the gain
toward their product instead of jumping, and applies it in place to a range of frames. It is
deliberately not a resampler or limiting stage: the caller owns the sample rate and chooses a mono,
interleaved or 16-bit path.

## Contents

| File | What it is |
| --- | --- |
| `GainProcessor.kt` | The processor: `setStage`/`clearStage`, `targetGain`, `appliedGain`, `resetGain`, `process(buffer, offset, count, envelope)` for mono floats, `processInterleaved(buffer, channels, offsetFrames, frameCount, envelope)` for interleaved floats, and `processPcm16(buffer, channels, offsetFrames, frameCount, envelope)` for signed 16-bit PCM. Also `FrameEnvelope`, the per-frame multiplier hook, and constants for the starting gain, default maximum stage, default ramp step and clamp range. |

## Behaviour to know

- The target is the product of every registered stage, and an empty registry is unity. Setting a key
  replaces its scale; clearing a key leaves the others. Each scale is clamped to `0.0..maxGain`
  (default `5.0`), so a stage cannot invert phase or run away.
- A fresh processor starts at unity applied gain (`STARTING_GAIN`), so it passes audio unchanged.
  `resetGain(gain = STARTING_GAIN)` snaps the applied gain to a chosen level with no ramp — for
  example `resetGain(0.5)` to start a track's fade-in from half scale, or `resetGain(0.0)` to start
  from silence.
- Each frame is scaled by the gain in force when that frame starts, then the gain moves toward the
  target, never overshooting. The per-frame step is `rampStep` in both directions by default
  (symmetric). Pass `rampUpStep` and/or `rampDownStep` to make attack and decay independent; an
  unset direction falls back to `rampStep`.
- The step is a rate, not a duration. The default (`DEFAULT_RAMP_STEP`) is
  `1.0 / (0.010 s × 48_000 frames/s)`, about 0.00208 gain per frame, which reaches full scale in
  10 ms at 48 kHz. At another sample rate, pass `1.0 / (rampMillis / 1000.0 * sampleRate)`; for
  example `rampUpStep = 0.00005` and `rampDownStep = 0.0001` give a slow attack and fast decay.
- The ramp state persists across calls: a buffer processed mid-ramp continues from where the
  previous call stopped.
- **Frame layout.** `process` treats each float as one mono frame. `processInterleaved` reads
  groups of `channels` float samples per frame and applies one gain to every channel of that frame,
  so the ramp advances once per frame rather than once per sample. `processPcm16` does the same for
  signed 16-bit PCM (with `channels = 1` by default for mono): it multiplies in double precision,
  rounds to the nearest integer and clamps to `-32768..32767`, so a boost saturates instead of
  wrapping. The interleaved and PCM16 methods accept a frame range (`offsetFrames`/`frameCount`,
  defaulting to the whole buffer) and require the buffer to hold whole frames.
- **Per-frame envelope.** Pass a `FrameEnvelope` to multiply an app-owned envelope (such as an
  end-of-track fade-out) on top of the applied gain: the effective gain is `applied * gainAt(frame)`.
  `frame` is zero-based within the requested range of the current call, so add the call's start
  frame if the envelope depends on track position. The product is clamped with the output sample.
- Float output is clamped to `-1.0..1.0` (`MIN_SAMPLE`..`MAX_SAMPLE`) in double precision before
  narrowing to float, so a boost saturates instead of wrapping. PCM16 output is clamped to the
  signed 16-bit range.
- The fast path returns without touching the buffer when the target and the applied gain are both
  unity, no envelope is supplied, and the whole buffer is requested. It does not clamp, so
  out-of-range float samples survive; pass a sub-range (`offset`/`count` or the frame range) or an
  envelope when a buffer must be clamped at unity. PCM16 samples are always in range by type, so
  the fast path is safe there.
- The registry is copy-on-write and swapped with an atomic compare-and-set, so `setStage` and
  `clearStage` may run on several threads at once without losing a change, while the audio thread
  calls a process method; it reads one reference and never locks or retries. `targetGain` is safe to read from any thread. `appliedGain`, `resetGain` and the
  ramp are single-consumer: exactly one thread may call them.

## Using it

```kotlin
val gain = GainProcessor(
    rampUpStep = 0.00005, // slow attack
    rampDownStep = 0.0001, // fast decay
)

gain.setStage("master", 0.8) // target 0.8, fades from unity
gain.setStage("duck", 0.5) // target 0.4
gain.clearStage("duck") // target back to 0.8

gain.process(samples) // a whole mono float buffer
gain.process(samples, offset = 64, count = 256) // one range of it

// Interleaved stereo float buffer, one gain per stereo frame.
gain.processInterleaved(stereoFloats, channels = 2)

// Interleaved stereo 16-bit PCM with an end-of-track fade-out envelope.
val fade = FrameEnvelope { frame -> ((fadeFrames - (callStartFrame + frame)).toDouble() / fadeFrames).coerceIn(0.0, 1.0) }
gain.processPcm16(stereoShorts, channels = 2, envelope = fade)

// Start a new track by resetting the applied gain so its target ramps in from half scale.
gain.resetGain(0.5)

// Inside an audio-output renderer only buffer[0 until frames] is this call's audio,
// and the buffer may be larger, so process exactly that range.
val renderer = AudioRenderer { buffer, frames ->
    source.render(buffer, frames)
    gain.process(buffer, 0, frames)
    frames
}
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android, JVM, JS
- **Source sets:** `commonMain`, `commonTest`, `jvmTest`
- **SAGE dependencies:** none (leaf)
- **Tests:** `GainProcessorTest` — 34 cases pinning the registry product and clamping, the starting
  gain and the default step, symmetric and asymmetric ramps, `resetGain`, mono and interleaved float
  range processing and clamping, the PCM16 rounding and clamping paths, the `FrameEnvelope` hook and
  the fast path. `GainProcessorConcurrencyTest` (JVM) sets and clears stages from several threads at
  once.
