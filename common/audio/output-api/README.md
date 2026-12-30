# `:common:audio:output-api`

> The pull-based audio-output contract: a render callback, the output interface, its open-time
> options, its stream facts and its error listener.

A leaf module of interfaces and value types. Nothing here opens a device: an app binds `AudioOutput`
to the implementation its target provides, and a test binds it to `:common:audio:output-fake`. The
contract stays free of Android and `javax.sound` types, so every target compiles it unchanged.

## Contents

| File | What it is |
| --- | --- |
| `AudioRenderer.kt` | `fun interface AudioRenderer`: `render(buffer: FloatArray, frames: Int): Int` — the pull callback an output calls for the next chunk of interleaved frames. |
| `AudioOutput.kt` | `interface AudioOutput`: `sampleRate`, `framesPlayed` (the audio clock), `streamFacts`, `start()`, `stop()`, `pause()`, `resume()`, `flush()` and `setErrorListener(listener)`. |
| `AudioStreamOptions.kt` | `data class AudioStreamOptions`: how an output opens its stream — channel count, requested performance and sharing modes, desktop line buffer, usage, content type and sample-rate conversion. Constants `MONO`, `STEREO`, `MAX_CHANNELS` (8). |
| `AudioStreamFacts.kt` | `data class AudioStreamFacts`: performance mode, sharing mode, frames per burst, the reported latency in milliseconds (nullable), the channel count (default `1`) and the silence the output added: `shortfallFrames` (default `0`) and `underrunFrames` (nullable). |
| `AudioOutputError.kt` | `class AudioOutputError(kind, message, cause)` with `Kind` `Disconnected`, `StreamFailed`, `RendererFailed`; and `fun interface AudioOutputErrorListener`. |
| `AudioPerformanceMode.kt` | `enum AudioPerformanceMode`: `LowLatency`, `None`. |
| `AudioSharingMode.kt` | `enum AudioSharingMode`: `Exclusive`, `Shared`, `Unspecified`. |
| `AudioUsage.kt` | `enum AudioUsage`: `Media`, `Game`, `VoiceCommunication`, `Alarm`, `Notification`, `AssistanceSonification`, `AssistanceNavigationGuidance`, `Assistant`. |
| `AudioContentType.kt` | `enum AudioContentType`: `Music`, `Speech`, `Movie`, `Sonification`. |

## Behaviour to know

- **Channels and interleaving.** A frame holds one sample per channel, `streamFacts.channelCount` of
  them, set by `AudioStreamOptions.channelCount`. Mono (`1`, the default) is one sample per frame, as
  before; stereo interleaves left and right, so `buffer[2 * i]` and `buffer[2 * i + 1]` are frame
  `i`. Counts (`frames`, the return value, the clock, the burst size) are always in frames.
- **The fill contract.** `AudioRenderer.render` is asked for at most `streamFacts.framesPerBurst`
  frames per call, sometimes fewer. It fills `buffer[0 until frames * channelCount]` with samples in
  `[-1.0, 1.0]` and returns `frames`. A source that runs dry may fill fewer and return the number it wrote: the
  output pads the rest of that render window with silence and plays the whole window. A return value
  outside `0..frames` is clamped.
- **The clock.** `framesPlayed` is the frames the stream has consumed (played), counted in whole
  render windows: padding silence after a short render and underrun silence count, because the device
  played them. On a real output it comes from the platform's playback position. It is `0` before the
  first `start`, advances only as frames are played, and never moves backwards. `stop()` and
  `pause()` freeze it; a later `start` or `resume` continues from where it stopped. Frames rendered
  but never played (those discarded by `stop` or `flush`) do not advance it. Subtracting `streamFacts.latencyMillis` (as frames)
  approximates what is audible now.
- **Added silence.** Two counts in `streamFacts` say how much silence the output added in steady
  playback, in frames. `shortfallFrames` is what renders returned too few; the platform sees full
  buffers then, so nothing else reports it. `underrunFrames` is what the stream played because a render
  came too late, or `null` when the output cannot tell. No frame is in both. They only grow while the
  stream is open, are `0` and `null` while none is, and start again from `0` when `start` opens the next
  one, so read them before `stop()`. Left out as normal: short renders while an output primes, those
  until the renderer first fills a window after a start, a resume or a flush (at most half a second
  of audio), and the gaps a pause, a flush or a stop makes. The end of a source looks just like a source that fell
  behind, so a renderer that is silent on purpose writes the silence and returns `frames`.
- **Options.** `AudioStreamOptions` is fixed when the output is built. Its defaults are the
  behaviour from before options existed: mono, each output's own performance and sharing modes
  (`null` means "the output's default"), its own line buffer, `Media` usage with `Music` content, and
  sample-rate conversion allowed. Each output applies the fields it has a platform knob for and
  ignores the rest; its README says which.
- **The facts are mostly fixed.** Channel count, performance mode, sharing mode and burst size are
  fixed when the output is built, or, where the platform negotiates them (Android), become what it granted once
  `start` has opened the stream. `latencyMillis` may be `null` until `start` has opened the platform stream.
- **Ownership.** `start` renders on the output's own thread and never blocks the caller beyond
  opening the stream; `stop` is safe when not started and safe to repeat.
- **Pause, resume and flush.** An output is stopped, playing or paused; paused counts as started, so
  `start()` while paused does nothing and `stop()` ends the pause. `pause()` keeps the audio already
  rendered and the device open, stops calling the renderer and freezes the clock; `resume()` plays on
  from the kept audio. `flush()` discards rendered-but-unplayed audio while playing or paused (for a
  seek) and leaves that state alone; a platform may still play the few milliseconds already handed
  to the device. All three do nothing while stopped and return after at most a short bounded wait.
- **Failures.** `start` throws `IllegalStateException` on every target when the stream cannot open
  or start, with the platform's exception as the cause.
- **One render thread.** The renderer is never called from two threads at once. A `start` that
  would overlap a render thread left running by an earlier abandoned `start` or a slow `stop` waits
  for it, bounded, and throws `IllegalStateException` if it is still running.
- **Renderer exceptions.** An exception from `render` after `start` has returned is caught and logged
  on the render thread; the output stops feeding and the stream winds down, so the clock stops.
  Nothing reaches the thread's uncaught-exception handler. Recover with `stop()` and `start()`.
- **The error listener.** `setErrorListener` hears, once per failed stream, why a started output went
  silent on its own: `Disconnected` (the device went away), `StreamFailed` or `RendererFailed`. A
  `stop()` never reports. It is called on the output's render thread after that stream has stopped
  feeding — never on the platform's real-time or error thread, never under the output's locks — so it
  may call `stop()` and `start()` directly. The output stays started but silent until it does.

## Using it

```kotlin
val output: AudioOutput = anAppSuppliedOutput

// A stereo output, built by the app's binding: AudioStreamOptions(channelCount = AudioStreamOptions.STEREO)
output.setErrorListener { error ->
    if (error.kind == AudioOutputError.Kind.Disconnected) {
        output.stop()
        output.start()                       // reopen on the new default device
    }
}
output.start()
try {
    val clock = output.framesPlayed          // frames the device has played
    val chunk = output.streamFacts.framesPerBurst
    // ... size a resampler or a progress readout from `clock` and `chunk`
    output.pause()                           // keeps the queued audio
    output.flush()                           // seek: drop it instead
    output.resume()
} finally {
    output.stop()
}
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android, JVM, JS
- **Source sets:** `commonMain`, `commonTest` (`AudioStreamOptionsTest`: the option defaults, the
  defaults of `AudioStreamFacts`' channel count and silence counts, and the channel-count and line-buffer checks)
- **SAGE dependencies:** none (leaf)
