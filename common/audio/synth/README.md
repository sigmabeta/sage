# `:common:audio:synth`

> Deterministic mono synth rendering: sine, square and seeded noise, shaped by a time-based envelope and mixed into a caller-supplied float buffer.

A leaf module with no dependencies beyond `kotlin.math`. It draws audio frames and nothing else: no
audio output, no clock, no platform API. The caller supplies the buffer, sample rate, note length and
gain, so a note renders identically on every target.

## Contents

| File | What it is |
| --- | --- |
| `Waveform.kt` | `Waveform.Sine`, `Waveform.Square(dutyCycle)` (clamped to 0..1, read as `effectiveDutyCycle`) and `Waveform.Noise(seed, filter)`; `NoiseFilter.None`, `NoiseFilter.LowPass(cutoffHz)` and `NoiseFilter.HighPass(cutoffHz)`. |
| `Envelope.kt` | `Envelope(attackSeconds, decaySeconds, sustainLevel, releaseSeconds)` and `shape(noteFrames, sampleRate)`: its stage lengths in frames and `amplitudeAt(frame)`. |
| `Synth.kt` | `Synth.render(...)` — one note added into a mono `FloatArray`; `Synth.MIN_SAMPLE` and `Synth.MAX_SAMPLE`. |

## Behaviour to know

- `Synth.render` adds into the buffer, so several calls mix. Every written sample is clamped to
  `Synth.MIN_SAMPLE..Synth.MAX_SAMPLE` (`-1f..1f`), whatever the gain.
- Each call renders one note from phase zero: call once per note, not once per buffer chunk.
- `render` renders one whole note from phase zero and takes no start frame, so a pull renderer must
  pre-render a click into a buffer and copy the window it needs; it cannot resume a click across
  render boundaries.
- The envelope is time-based: stage lengths are seconds × sample rate, rounded to frames. When the
  note is shorter than all its stages they squeeze proportionally and release keeps the frames that
  remain, so a release is never skipped and the last frame of the note is exactly zero.
- `Waveform.Noise` is deterministic from its seed — an integer LCG that behaves the same on every
  target, so the same seed and the same frames produce identical samples and different seeds differ.
- Noise filters are one-pole and computed at the render's sample rate, so a tick's brightness does
  not depend on the rate. Low-pass gives a duller burst, high-pass a sharper click.
- The render path allocates nothing per frame; one small voice object is created per call.
- The renderer is stateless: no locks, no shared state. Concurrent calls must write disjoint regions
  of their buffers, which is the normal case when each producer owns its own mix buffer.

## Using it

```kotlin
val sampleRate = 44_100
val envelope = Envelope(
    attackSeconds = 0.005,
    decaySeconds = 0.08,
    sustainLevel = 0.4,
    releaseSeconds = 0.1,
)
val buffer = FloatArray(sampleRate) // one second of mono frames

// A one-second A4 note at half scale.
Synth.render(
    waveform = Waveform.Sine,
    frequencyHz = 440.0,
    sampleRate = sampleRate,
    envelope = envelope,
    output = buffer,
    gain = 0.5,
)

// A short noise tick mixed on top, starting 200 ms in.
Synth.render(
    waveform = Waveform.Noise(seed = 12, filter = NoiseFilter.HighPass(cutoffHz = 8_000.0)),
    frequencyHz = 0.0,
    sampleRate = sampleRate,
    envelope = Envelope(0.0, 0.02, 0.0, 0.01),
    output = buffer,
    offset = sampleRate / 5,
    frameCount = sampleRate / 10,
)
```

## Module facts

- **Plugin:** `sage.kmp`
- **Targets:** Android, JVM
- **Source sets:** `commonMain`, `commonTest`
- **SAGE dependencies:** none (leaf; standard library and `kotlin.math` only)
- **Tests:** `EnvelopeTest` (stage frames from seconds, attack/decay/sustain shape, release ending at
  zero, squeezing a short note), `SynthTest` (sine and square frequency at 44.1 and 48 kHz, duty
  cycle and its clamp, offset and mixing, output clamp at high gain), `NoiseTest` (seed determinism,
  filter effect and smoothing, tick decay).
