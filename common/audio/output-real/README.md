# `:common:audio:output-real`

> The production audio outputs: Oboe through a lock-free ring on Android, a `SourceDataLine` on
> desktop, each fed by a dedicated render thread.

The production implementations of `:common:audio:output-api`. Both pull mono floats from the
renderer on their own thread. On Android the thread writes them into a lock-free ring that an Oboe
stream's audio callback drains; on desktop it converts them to signed 16-bit PCM and writes them to a
line. `commonMain` is empty: each target's implementation lives in its own source set.

The Android native code (the Oboe stream, the ring and the JNI functions) is in
`:common:audio:output-native`, which this module pulls in at run time for Android only.

## Contents

| Type | Source set | What it is |
| --- | --- | --- |
| `AndroidAudioOutput` | `androidMain` | `class AndroidAudioOutput(sampleRate: Int, renderer: AudioRenderer)`: the `AudioOutput` over an Oboe stream (mono float, low latency, exclusive where granted). |
| `NativeAudio` | `androidMain` | `internal object`: the thin JNI surface, `external` functions plus `loadNativeLib()`. |
| `DesktopAudioOutput` | `jvmMain` | `class DesktopAudioOutput(sampleRate: Int, renderer: AudioRenderer, framesPerBurst: Int = 512)`: the `AudioOutput` over `javax.sound.sampled.SourceDataLine`. |

## Behaviour to know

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
  half a burst, between 0.25 and 2 ms, and checks again. The ring holds 8192 frames, so the target
  always fits.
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
- **Facts.** Performance mode `None`, sharing mode `Shared`, burst size the constructor's
  `framesPerBurst`.
- **No device.** `start()` throws `IllegalStateException` when the line cannot open or start; the
  cause is the platform's `LineUnavailableException`, `IllegalArgumentException` (format not
  supported) or `SecurityException`. `stop()` is safe to call afterwards.
- **Renderer exceptions.** One thrown on the render thread is printed to `System.err`; the thread
  stops feeding, the line plays what it holds and then starves, and the clock stops. `stop()` and
  `start()` recover.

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

output.start()
// ... read output.framesPlayed as the audio clock, size buffers from output.streamFacts
output.stop()
```

## Module facts

- **Plugin:** `sage.kmp`
- **Targets:** Android, JVM
- **Source sets:** `commonMain` (empty), `androidMain` (the Oboe output and its JNI object),
  `jvmMain` (the desktop output), `jvmTest` (the desktop smoke test), `androidDeviceTest` (the
  instrumented test)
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
  on two threads. With no audio line available (`start()` throws) each prints why and passes.
  `AndroidAudioOutputDeviceTest` (instrumented, run with
  `./gradlew :common:audio:output-real:connectedAndroidDeviceTest` on a connected device; the gate
  does not run it) opens a 48 kHz stream, plays a quiet 440 Hz sine for about 300 ms, checks the clock
  advances, freezes on `stop()` and resumes on a restart, and checks every native call came from the
  render thread. Two more pin the failure model: a renderer that throws after `start()` is called once,
  the clock stops and the process survives; and a renderer that blocks while priming makes `start()`
  time out, a second `start()` refuse while that thread runs, and a third succeed once it ends. The
  first logs the granted facts under the tag `SageAudioOutput` and sends them as instrumentation
  status keys (`sage_audio_performance_mode`, `sage_audio_sharing_mode`,
  `sage_audio_frames_per_burst`, `sage_audio_latency_ms`), which `am instrument -r` prints.
