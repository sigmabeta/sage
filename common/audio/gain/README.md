# `:common:audio:gain`

> Keyed gain stages whose product is the target, an anti-click ramp and an output clamp for mono float frames.

A leaf module with no dependencies. A `GainProcessor` holds a registry of named scales, fades the gain
toward their product instead of jumping, and applies it in place to a range of mono float frames. It
is deliberately not a stereo, resampling or limiting stage: the caller owns the frame layout and
passes one channel at a time.

## Contents

| File | What it is |
| --- | --- |
| `GainProcessor.kt` | The processor: `setStage`/`clearStage`, `targetGain`, `appliedGain` and `process(buffer, offset, count)`. Constants for the starting gain, default maximum stage, default ramp step and clamp range. |

## Behaviour to know

- The target is the product of every registered stage, and an empty registry is unity. Setting a key
  replaces its scale; clearing a key leaves the others. Each scale is clamped to `0.0..maxGain`
  (default `5.0`), so a stage cannot invert phase or run away.
- A fresh processor starts at unity applied gain (`STARTING_GAIN`), so it passes audio unchanged.
  Each frame is scaled by the gain in force when that frame starts, then the gain moves toward the
  target by at most `rampStep` — the same bound up and down, never overshooting. A stage change
  therefore fades instead of clicking.
- The step is a rate, not a duration. The default (`DEFAULT_RAMP_STEP`) is
  `1.0 / (0.010 s × 48_000 frames/s)`, about 0.00208 gain per frame, which reaches full scale in
  10 ms at 48 kHz. At another sample rate, pass `1.0 / (rampMillis / 1000.0 * sampleRate)`.
- The ramp state persists across `process` calls: a buffer processed mid-ramp continues from where
  the previous call stopped.
- Every output sample is clamped to `-1.0..1.0` (`MIN_SAMPLE`..`MAX_SAMPLE`) in double precision
  before narrowing to float, so a boost saturates instead of wrapping.
- The fast path returns without touching the buffer when the target and the applied gain are both
  unity and the whole buffer is requested. It does not clamp, so out-of-range samples survive; pass
  a sub-range (`offset`/`count`) when a buffer must be clamped at unity.
- The registry is copy-on-write and published through a `@Volatile` field, so `setStage` and
  `clearStage` may run on any thread while the audio thread calls `process`, with no lock on the
  audio thread. `targetGain` is safe to read from any thread. `appliedGain` and the ramp are
  single-consumer: exactly one thread may call `process`.

## Using it

```kotlin
val gain = GainProcessor(rampStep = 1.0 / (0.005 * 48_000.0)) // 5 ms ramp at 48 kHz

gain.setStage("master", 0.8) // target 0.8, fades from unity
gain.setStage("duck", 0.5) // target 0.4
gain.clearStage("duck") // target back to 0.8

gain.process(samples) // a whole buffer
gain.process(samples, offset = 64, count = 256) // one range of it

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
- **Source sets:** `commonMain`, `commonTest`
- **SAGE dependencies:** none (leaf)
- **Tests:** `GainProcessorTest` — 16 cases pinning the registry product and clamping, the starting
  gain and the default step, both ramp directions, the state across calls, range processing, the
  output clamp and the fast path.
