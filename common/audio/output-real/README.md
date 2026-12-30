# `:common:audio:output-real`

> The production audio outputs: Oboe through a lock-free ring on Android, a `SourceDataLine` on
> desktop, each fed by a dedicated render thread.

The production implementations of `:common:audio:output-api`. Both pull interleaved floats (mono by
default) from the renderer on their own thread. On Android the thread writes them into a lock-free
ring that an Oboe stream's audio callback drains; on desktop it converts them to signed 16-bit PCM
and writes them to a line. Each target's implementation lives in its own source set; they share only
the counting of added silence and the hand-off of the warnings about it.

The Android native code (the Oboe stream, the ring and the JNI functions) is in
`:common:audio:output-native`, which this module pulls in at run time for Android only.

## Contents

| Type | Source set | What it is |
| --- | --- | --- |
| `AndroidAudioOutput` | `androidMain` | `class AndroidAudioOutput(sampleRate: Int, options: AudioStreamOptions, log: (String) -> Unit, renderer: AudioRenderer)`, plus `(sampleRate, options, renderer)`, which logs to logcat, and `(sampleRate, renderer)` for the default options too: the `AudioOutput` over an Oboe stream (interleaved float, low latency and exclusive by default, where granted). The renderer comes last so it can be a trailing lambda. |
| `SilenceMeter` | `commonMain` | `internal class`: counts the silence one stream adds and warns when it keeps growing. |
| `WarningHandOff` | `jvmSharedMain` | `internal class`: takes the warnings from the render thread to the app's `log`. |
| `NativeAudio` | `androidMain` | `internal object`: the thin JNI surface, `external` functions plus `loadNativeLib()`. |
| `DesktopAudioOutput` | `jvmMain` | `class DesktopAudioOutput(sampleRate: Int, renderer: AudioRenderer, framesPerBurst: Int = 512, options: AudioStreamOptions = AudioStreamOptions(), log: (String) -> Unit = <System.err>)`: the `AudioOutput` over `javax.sound.sampled.SourceDataLine`. |

## Behaviour to know

### Added silence, on both targets

- **What counts.** `streamFacts.shortfallFrames` grows by what a render returned too few. Not counted:
  the renders that prime an empty buffer (Android's ring; on desktop as many frames as the line holds)
  after a start or a flush, and then, as after a resume, the short renders until the first full one,
  for at most 500 ms of audio. A renderer that never fills a window is therefore counted from then on.
- **The warning.** Once 250 ms of silence is added within 10 s, the render thread warns and says how
  much; it then stays quiet for 10 s. An occasional hiccup only shows in the counts. The warning
  goes to logcat at WARN under `SageAudioOutput` on Android and to `System.err` on desktop.
- **The app's own log.** Pass `log` to the constructor and it gets the warning's text instead. It is
  called on a short-lived daemon thread, never on the render thread or Oboe's callback, so it may be
  slow, block, throw or call the output: rendering, `stop()` and a restart don't wait for it.
  - An output calls it with one warning at a time, in order. Two outputs given the same `log` may call
    it at once.
  - A warning may still arrive after `stop()` has returned.
  - While `log` is busy only the latest warning waits. Once `log` returns it gets that one, ending in
    how many it replaced: `(Earlier warnings not passed on: 2.)`. A `log` that never returns gets no
    more warnings, and nothing goes to the platform's log instead: writing there could block the render
    thread too. The counts in `streamFacts` still show the open stream's silence.
  - If no thread can be started, the warning waits for the next one in the same way, and is lost if none
    follows.
  - The thread is a daemon, so a warning from just before the process exits may be lost.
  - Anything `log` throws goes to the platform's log above, from that same thread.
  - Only this warning goes there. Failures go to the error listener and the platform's log.
- **Per stream.** Both counts read `0` and `null` after `stop()`, and the next stream counts from `0`.
  After a stream has failed they stay readable until `stop()`, so an error listener can read them.

### Android

- **Threading.** `start()` starts a daemon thread named `sage-audio-output` and waits, at most 5 s,
  for it to open the stream, prime the ring and start the stream. That thread makes every native
  call for its stream (a guard records the calling thread, then refuses any other) and does all
  rendering: Oboe's audio callback only copies from the ring,
  and plays silence on an underrun. `stop()` clears the thread's flag and joins it with a 2 s bound;
  the thread stops and closes the stream on its way out. The thread asks for
  `THREAD_PRIORITY_URGENT_AUDIO` and keeps its default priority if refused.
- **One render thread.** Before starting a new thread, `start()` joins the previous one (from a
  `stop()`, a failed `start()` or one it abandoned on a timeout) with a 2 s bound, and throws
  `IllegalStateException` if it is still running, so the renderer is never called from two threads.
  A thread abandoned while priming stops rendering and closes its stream unstarted.
- **Feeding the ring.** Before starting the stream the thread fills the ring to its full target,
  rendering through the renderer, so the stream's first callbacks play rendered audio; the last
  priming call may ask for less than a burst. After that it
  renders one burst at a time, the size Oboe reports, while the ring
  holds no more than its target: 10 ms of audio or 4 bursts, whichever is more. Otherwise it parks for
  half a burst, between 0.25 and 2 ms, and checks again. It never renders frames the ring has no
  room for, so every rendered frame is played unless a flush drops it or the stream closes with it still
  queued: on a stop, a stream error or a renderer exception.
- **The clock.** `framesPlayed` is the stream's `getFramesRead()` plus the frames read by earlier
  streams: the frames the stream has consumed, not the frames the speaker has finished. Oboe counts
  what its mixer or DSP took, which runs ahead of the speaker by roughly the output latency. It is
  counted in whole render windows, so the silence that pads a short render counts; frames the stream
  consumed as silence during an underrun count too, and priming the ring before the stream starts
  keeps the startup free of that silence. The render thread publishes it after every step, so it lags
  the stream by at most about one park. `stop()` freezes it at the last published value; frames the
  stream reads while it winds down are not counted, so a restart continues from exactly the frozen
  value. A consumer that lines a visual beat up with this clock subtracts
  `streamFacts.latencyMillis`, which approximates what is audible.
- **Underruns.** `streamFacts.underrunFrames` is the silence Oboe's callback played from an empty ring
  while the stream was playing. The callback only bumps an atomic; the render thread reads it every 250 ms
  and leaves out what a pause or a flush added. What the platform's own mixer drops after the callback
  isn't in it.
- **Facts.** While a stream is open, `streamFacts` reports what Oboe granted that stream: the
  performance and sharing modes, the burst size and `calculateLatencyMillis()`, which the render
  thread refreshes every 250 ms. Devices on OpenSL ES report no latency. While none is open (before
  `start()` and after `stop()`) it reports the requested modes (`LowLatency`, `Exclusive`), a burst
  of 256 frames and no latency. The facts belong to each stream, so a late stream that `start()`
  abandoned cannot overwrite a newer one's.
- **Failures.** `start()` throws `IllegalStateException` when the stream cannot open, prime or
  start, with the cause: Oboe's reason, a native library that cannot load, or anything else thrown
  on the way (it is handed to `start()`, never to the thread's uncaught-exception handler). It also
  throws when opening takes longer than 5 s or the calling thread is interrupted while waiting; it
  then restores the interrupt flag, and the thread closes the stream unstarted if it opens later.
  `stop()` is safe to call afterwards. After a device disconnect Oboe closes the stream and
  it stays silent until `stop()` and `start()` open a new one.
- **Renderer exceptions.** One thrown while priming fails `start()` (it is the cause). One thrown
  after `start()` has returned is logged with `Log.e` under the tag `SageAudioOutput`; the thread
  stops feeding, stops and closes the stream, and the clock freezes. It never reaches the thread's
  uncaught-exception handler, which would kill the process. `stop()` and `start()` recover.
- **Options.** Honours the channel count, the requested performance mode (default `LowLatency`) and
  sharing mode (default `Exclusive`), usage and content type (passed to Oboe as the AAudio /
  `AudioAttributes` values; defaults `Media` and `Music`, Oboe's own defaults) and
  `sampleRateConversion` (on: Oboe resamples at `Medium` quality, as before; off: no Oboe resampler,
  so any conversion is left to the platform, which may cost the low-latency path). Usage and content
  type take effect on AAudio from API 28. `lineBufferFrames` is desktop-only and ignored. Before a
  stream opens, `streamFacts` reports the requested modes and channel count.
- **Channels.** Oboe opens the stream with the requested channel count and may convert it for the
  device; a stream that comes back with another count fails to open. The ring holds 16 384 samples
  (8192 stereo frames), of which the target takes at most all, and always moves whole frames.
- **Pause, resume and flush.** Each is a request the render thread applies, so every native call
  stays on it; the caller waits for it, at most 1 s. `pause()` pauses the Oboe stream; the ring and
  the device keep their audio, the renderer is not called and the clock freezes. Where the stream goes
  through Android's mixer, which plays a last few milliseconds after a pause, the call waits for them
  (about 30 to 60 ms, 100 at most), so the clock already includes them when it returns. The cap
  wins: with a mixer period of over about 90 ms, the last frames may still count after that. A stream
  error ends that wait. `resume()` refills
  the ring to its target, then restarts the stream. `flush()` discards the ring (the audio callback
  skips to the newest frame) and, while playing, refills it at once; what it dropped is free again
  right away, unless the callback is copying from the ring at that moment, when the refill waits for it
  (microseconds, 20 ms at most; if that runs out, the silence until the ring is full again may count as
  an underrun). The few milliseconds already in
  the device's own buffer still play and are counted, because the device does play them. Oboe's own
  flush is not used, since AAudio counts flushed frames as read and the clock would jump.
- **Errors.** Oboe's error callback runs on Oboe's own thread and only records the error; the render
  thread polls it every step, stops feeding, closes the stream and then calls the error listener on
  itself (`Disconnected` for Oboe's `ErrorDisconnected`, `StreamFailed` otherwise, with the Oboe result
  code in the message). A pause or resume that fails because the device is going away reports `Disconnected`
  too: at once when the call itself says so, and when it says the stream is closed or in a wrong state,
  after waiting at most 50 ms for the callback to say it. Any other failure is a `StreamFailed` without a
  wait. A renderer exception reports `RendererFailed`. The listener runs after the
  stream is closed and the thread will render no more, so it may call `stop()` and `start()`. A stream
  stopped before it could report tells nobody, so a listener set after `stop()` never hears it. A test
  hook raises an error through the same native path from a native thread of its own.
- **Minified apps.** The module publishes a keep rule for `NativeAudio`, whose name and `external`
  functions the JNI symbols embed.

### Desktop

- **Threading.** `start()` opens and starts the line, then hands rendering to a daemon thread named
  `sage-audio-output`. `stop()` stops the line (which unblocks a `write` in progress), joins that
  thread with a bounded timeout, then flushes and closes the line. Neither call renders on the
  caller's thread.
- **One render thread.** If that join timed out (the renderer was still running), the next `start()`
  joins the old thread again with a 2 s bound and throws `IllegalStateException` if it is still
  running, rather than start a second renderer.
- **The clock.** `framesPlayed` is `SourceDataLine.getLongFramePosition()` plus the frames played by
  earlier lines: frames the line has rendered, so frames still sitting in the line's buffer are not
  counted. The position therefore already accounts for that buffer on this target: do not subtract
  `streamFacts.latencyMillis` from it for visual sync. Every burst is written whole, a short render
  padded with silence, so that silence counts. It is frozen when the line closes and a restart
  continues from there.
- **Latency.** The line has no latency getter, so `streamFacts.latencyMillis` is the line buffer's
  duration, in milliseconds, and is `null` until `start()` has opened the line. It describes how far
  ahead writes run on this target, not a correction to subtract from the clock.
- **Underruns.** `javax.sound` doesn't say when a line ran empty, so `streamFacts.underrunFrames` is
  always `null` and a renderer that is late, rather than short, goes unreported.
- **Facts.** Performance mode `None`, sharing mode `Shared`, burst size the constructor's
  `framesPerBurst`, channel count from the options.
- **Options.** Honours the channel count (the line's format is interleaved 16-bit PCM with that many
  channels) and `lineBufferFrames` (default four bursts, 2048 frames at the default burst).
  `javax.sound` has no performance or sharing mode, usage, content type or resampler switch, so those
  options are ignored; a rate the mixer cannot run fails `start()`.
- **Float conversion cost.** The renderer fills floats and the render thread converts each sample to
  16-bit (a clamp, a multiply and a round) into a reused byte buffer: `sampleRate × channels`
  conversions a second, about 88 000 for 44.1 kHz stereo, with no allocation. That is small next to
  any synthesis, so there is no separate 16-bit render path.
- **Pause, resume and flush.** `pause()` stops the line, which keeps its buffer and its position; the
  render thread waits (a write the stop cut short finishes after `resume()`), so the renderer is not
  called and the clock freezes. `resume()` starts the line again; it first plays the kept audio, then
  the thread renders on. `flush()` flushes the line and drops the burst being rendered or written,
  so the next audio is freshly rendered. One exception: a write that races the flush may put old audio in
  the emptied line, which can play for an instant before the render thread empties it again. A dropped
  burst counts neither as added silence nor towards refilling the line. The clock never moves backwards
  across a flush.
- **No device.** `start()` throws `IllegalStateException` when the line cannot open or start; the
  cause is the platform's `LineUnavailableException`, `IllegalArgumentException` (format not
  supported) or `SecurityException`. `stop()` is safe to call afterwards.
- **Renderer exceptions and line failures.** A renderer exception, or a line that stops taking audio
  while playing, is printed to `System.err`; the thread stops feeding, the line plays what it holds
  and then starves, and the clock stops. The thread then calls the error listener on itself:
  `RendererFailed`, `Disconnected` when the line closed under it (`javax.sound` has no disconnect
  event; a lost device shows up as a closed or failing line), or `StreamFailed`. A `stop()` never
  reports, not even when the failure came first and the thread was still logging it, so a listener set
  after `stop()` never hears the old stream. `stop()` and `start()` recover, from inside the listener too.

## Using it

```kotlin
val renderer = AudioRenderer { buffer, frames ->
    buffer.fill(0f, 0, frames)              // fill exactly `frames` mono floats
    frames
}

// androidMain
val output: AudioOutput = AndroidAudioOutput(sampleRate = 48_000, renderer = renderer)
// jvmMain
val output: AudioOutput = DesktopAudioOutput(sampleRate = 44_100, renderer = renderer)

// Stereo, for a game, with a bigger desktop line: the renderer then fills frames * 2 samples.
val options = AudioStreamOptions(
    channelCount = AudioStreamOptions.STEREO,
    usage = AudioUsage.Game,
    lineBufferFrames = 4_096,
)
val stereo: AudioOutput = AndroidAudioOutput(48_000, options) { buffer, frames ->
    buffer.fill(0f, 0, frames * 2)          // left, right, left, right, ...
    frames
}
val desktopStereo: AudioOutput = DesktopAudioOutput(44_100, renderer, options = options)

// With the app's own log for the warning about a renderer that doesn't keep up.
val logged: AudioOutput = AndroidAudioOutput(48_000, options, log = { appLog.warn(it) }, renderer = renderer)
val desktopLogged: AudioOutput = DesktopAudioOutput(44_100, renderer, log = { appLog.warn(it) })

output.start()
// ... read output.framesPlayed as the audio clock, size buffers from output.streamFacts
output.stop()
```

## Module facts

- **Plugin:** `sage.kmp`
- **Targets:** Android, JVM
- **Source sets:** `commonMain` (`SilenceMeter`) and its `commonTest`, `jvmSharedMain` in `src/main/java`
  (`WarningHandOff`) and its `jvmSharedTest`, `androidMain` (the Oboe output and its JNI object),
  `jvmMain` (the desktop output), `jvmTest` (the desktop tests), `androidHostTest` (the mappings and
  the warning log's wiring), `androidDeviceTest` (the instrumented test)
- **SAGE dependencies:** `:common:audio:output-api` (`api`), `:common:audio:output-native`
  (`runtimeOnly`, Android only)
- **Native toolchain:** the Android target builds `:common:audio:output-native` with CMake and the
  pinned NDK, so a consumer's Android build needs both installed. An app that keeps SAGE in a
  subdirectory and lets its CI setup resolve native modules automatically (`android-native: auto`) has
  no CMake files outside SAGE's own tree to find, so the setup skips the NDK and CMake and the Android
  build fails; set `android-native: 'true'` there so both are installed. An app that ships its own
  `libc++_shared.so` adds a `pickFirsts` rule for `**/libc++_shared.so` to avoid a duplicate-file
  packaging error.
- **Consumer keep rules:** `consumer-rules.pro` (keeps `NativeAudio`)
- **Tests:** `DesktopAudioOutputTest` renders a short 440 Hz tone and waits on a bounded deadline
  for `framesPlayed` to advance; checks a throwing renderer is called once, never reaches the
  uncaught-exception handler, and recovers on `stop()`/`start()`; and checks a `start()` after a
  timed-out `stop()` throws while the old renderer is blocked, then succeeds with the renderer never
  on two threads. It also pins the mono defaults; checks pause, resume and flush do nothing while
  stopped; plays a stereo line (interleaved buffers of two samples a frame); checks a bigger
  `lineBufferFrames` gives a longer line; checks pause freezes the clock and the renderer and resume
  carries on; checks flush while playing and paused keeps the clock moving forward; checks `stop()`
  ends a pause; and checks the error listener hears a throwing renderer (`RendererFailed`, on the
  render thread, once) and a line closed under the thread (`Disconnected`, with a restart from inside
  the listener), and that `stop()` never reaches it. With no audio line available (`start()` throws)
  each that needs a line prints why and passes. `StaleStreamFailureTest` needs no line: over a stand-in
  one it holds a failing render thread past `stop()`'s join, and checks the listener set for the next
  stream does not hear the old failure. `LineFailureClassificationTest` pins how a line failure is
  classified. `SilenceMeterTest` pins what counts as added silence and when it warns, on a test clock,
  and `DesktopShortfallTest` the same through a desktop output over a stand-in line: short and full
  renderers, the start, a flush, a resume and a restart. It also checks where the warning goes: `System.err`
  on the render thread without a `log`, or the `log` on another thread, which may block, even on
  `System.err` itself with a second warning coming, or throw.
  `WarningHandOffTest` pins the hand-off itself on both targets: a busy log, warnings that race it, no
  thread to start, and exceptions that cannot be printed. `AndroidWarningLogTest` pins that the
  Android output uses it.
  `DesktopFlushTest` checks over a stand-in line that a
  flush during a render (from the renderer or another thread, playing or paused), during a pause or
  just before a write leaves none of that burst in the line, that a dropped burst adds no shortfall, and
  that neither a flush still on its way to the line nor a pause that ended at once loses the next burst or
  passes for a failed line.
  `AndroidAudioOutputDeviceTest` (instrumented, run with
  `./gradlew :common:audio:output-real:connectedAndroidDeviceTest` on a connected device; the gate
  does not run it) opens a 48 kHz stream, plays a quiet 440 Hz sine for about 300 ms, checks the clock
  advances, freezes on `stop()` and resumes on a restart, and checks every native call came from the
  render thread. Two more pin the failure model: a renderer that throws after `start()` is called once,
  the clock stops and the process survives; and a renderer that blocks while priming makes `start()`
  time out, a second `start()` refuse while that thread runs, and a third succeed once it ends. The
  first logs the granted facts under the tag `SageAudioOutput` and sends them as instrumentation
  status keys (`sage_audio_performance_mode`, `sage_audio_sharing_mode`,
  `sage_audio_frames_per_burst`, `sage_audio_latency_ms`), which `am instrument -r` prints. The rest
  pin the defaults before open; play a stereo sine; open and play once per option (performance
  `None`, sharing `Shared`, two usage/content pairs, resampling off, and the ignored line buffer);
  check pause freezes the clock and the renderer and resume carries on; check the clock stands still from the moment
  `pause()` returns, over 20 pauses with and without latency tuning and on a shared stream; check a
  stream error during a pause ends its wait; check flush while playing and
  paused; check a stream error raised from a native thread reaches the listener on the render thread
  as `Disconnected`, stops the clock and recovers on a restart; check a throwing renderer reaches the
  listener, which restarts the output from inside the callback; check `stop()` never reaches it; and check a short renderer raises `shortfallFrames` and warns, a late one
  raises `underrunFrames`, and the silence while a flush refills the ring raises neither; and check a steady
  renderer raises neither, and warns of nothing, across a start and 20 quick resumes, with and without
  latency tuning. Four more check the warning: in logcat from the render thread without a `log`, on another
  thread with one, and a `log` that blocks or throws while the stream plays, stops and restarts.
  `AndroidAudioCallFailureDeviceTest` (instrumented too) makes a pause, a resume or the opening start fail
  with a given Oboe result, with and without a late error callback, and checks which are reported as
  `Disconnected`, which as `StreamFailed`, and that a failed `start()` tells only its caller.
  `AndroidAudioFlushDeviceTest` (instrumented too) checks that a flushed ring takes a full load again with
  no callback running, and, in stereo with and without latency tuning, that no rendered frame is lost and
  the renderer isn't called ahead of the stream after flushes while playing, while paused and in quick
  succession. A phone with bursts of over 1024 frames is the one that tests this hardest.
  A real unplug (headphones, Bluetooth) is a manual check.
