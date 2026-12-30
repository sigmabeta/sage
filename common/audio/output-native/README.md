# `:common:audio:output-native`

> The native half of the Android audio output: an Oboe stream fed from a lock-free ring buffer.

Build and packaging glue for `:common:audio:output-real`, never an API. It builds one shared
library, `libsage_audio_output.so`, from C++ sources with CMake and links Oboe through prefab. It has
no Kotlin sources: `:output-real` declares it `runtimeOnly` for Android, loads the library and calls it
through one thin object of `external` functions. Nothing compiles against this module.

The desktop output is `javax.sound` in `:output-real`'s `jvmMain`, so this native tree has no host build.

## Contents

| File (`src/main/cpp/`) | What it is |
| --- | --- |
| `CMakeLists.txt` | The `sage_audio_output` shared library, C++17, `-Wall -Wextra -Werror`, `find_package(oboe REQUIRED CONFIG)`, linked to `oboe::oboe`, `aaudio` and `log`. |
| `spsc_float_ring.h` | `SpscFloatRing<Capacity>`: a lock-free single-producer/single-consumer ring of float samples that moves whole interleaved frames and can discard what it holds. |
| `audio_engine.h` / `.cpp` | `StreamConfig` (the open-time options as codes) and `AudioEngine`: one Oboe output stream, its ring, the data callback and an error callback that records the error. |
| `jni_bridge.cpp` | The JNI functions behind `:output-real`'s `NativeAudio` object. |

## Behaviour to know

- **The ring.** 16 384 float samples (8192 stereo frames, about 170 ms at 48 kHz), a power of two so
  a counter maps to a slot with a mask. The two sides coordinate through monotonic 64-bit counters,
  each on its own cache line: the writer owns the write index and a discard mark, the reader the read
  index, and each publishes with a release store and reads the other's with an acquire load. Writes
  round down to whole frames (the channel count is the granule), so the reader only sees whole frames.
  A flush moves the discard mark to the write index; the reader skips to it on its next read, so the
  writer never touches the reader's index. The storage is a fixed array inside the engine, so neither
  side allocates. The render thread keeps a few milliseconds queued, or four bursts where that is more:
  7688 of the 8192 stereo frames on a phone with 1922-frame bursts.
- **Room after a flush.** What a flush dropped is free again at once, playing or paused, without waiting
  for a callback to skip it. The exception is a callback that is copying at that moment: the reader
  raises a flag around each read, and while it is up the writer counts the dropped samples as used.
  The writer sets the mark before it looks at the flag and the reader raises the flag before it loads the
  mark, all sequentially consistent, so a reader the writer missed is sure to skip them. `space()` is the
  room `write()` goes by.
- **The audio callback.** Oboe's data callback only copies from the ring into Oboe's buffer and pads
  with silence when the ring runs short (an underrun), adding that silence to a relaxed atomic counter
  only it writes. It never locks, allocates, logs or calls into
  the JVM. All rendering happens on `:output-real`'s render thread.
- **The Oboe stream.** Output, `Float`, the requested channel count (interleaved) and sample rate,
  and the requested performance mode, sharing mode, usage and content type; `:output-real`'s defaults
  are mono, `PerformanceMode::LowLatency`, `SharingMode::Exclusive`, `Usage::Media` and
  `ContentType::Music`. Oboe falls back to a shared stream, and to OpenSL ES on devices without
  AAudio, by itself. Format and channel conversion are allowed, so the stream takes interleaved floats
  in the requested layout; a stream that still opens with another channel count is closed and the
  open fails. Sample-rate conversion is `Medium` quality, or `None` when the options turn it off.
- **Pause and flush.** `pause()` calls `requestPause()`, which keeps the device's buffer, and
  `start()` resumes it. On an AAudio stream that isn't MMAP, Android's mixer still plays one more
  period after `requestPause()` returns (up to 32 ms on a slow tablet), so `pause()` waits half the
  device's buffer, at least 24 ms, plus 8 ms, for the frames read to stand still. The wait is worked
  out once, when the stream opens, and ends early when the stream fails. It is capped at 100 ms, and
  the cap wins: on a device whose mixer runs in periods longer than about 90 ms, the last frames may
  still count after `pause()` has returned. `flush()` only discards the ring; Oboe's own flush is not
  called, because AAudio counts flushed frames as read and the clock would jump.
- **The clock and the facts.** Frames read come from the stream's `getFramesRead()` (Oboe scales it
  to the requested rate when it resamples). The facts are the stream's granted performance and
  sharing modes, `getFramesPerBurst()`, `calculateLatencyMillis()` rounded to whole milliseconds
  (OpenSL ES streams report none) and the channel count.
- **Errors.** Oboe calls the error callback on a thread of its own. It records the error in an
  atomic for the render thread to poll (`nativeStreamError`), where the first one stays unless a disconnect
  replaces it, and logs to logcat under the tag
  `SageAudioOutput`; it makes no JNI call. After an error such as a device disconnect Oboe closes the
  stream, which stays silent until `:output-real` is stopped and started again. The callback is held
  through a `shared_ptr`, so Oboe's error thread can outlive the engine. `nativeRaiseError` records an
  error the same way from a short-lived native thread, for the device test. A failed open, start or
  pause throws `IllegalStateException` into Kotlin with Oboe's reason. Before a start or pause throws, it
  settles whether the device is going away. If the call returned `ErrorDisconnected`, that is recorded:
  AAudio doesn't call the error callback for a disconnect a pause returns. On any other
  failure it waits at most 50 ms for the callback, which may still be on its way: while a device goes away,
  AAudio passes on whatever its service, the HAL or the `AudioTrack` returned, so the code doesn't rule a
  disconnect out. `nativeFailNextCall` makes the next start or pause fail,
  for the device test.
- **The JNI surface.** `nativeOpen(sampleRate, config: IntArray): Long` (the engine handle; `config`
  is channel count, performance mode, sharing mode, usage, content type and sample-rate conversion,
  in `StreamConfig`'s order), `nativeStart`, `nativePause`, `nativeFlush`,
  `nativeWrite(handle, frames, count): Int` (copies `count` interleaved frames straight into the ring
  with `GetFloatArrayRegion`, returns how many fitted; a count that is not positive or needs more than
  the array holds writes nothing and returns 0), `nativeQueuedFrames`, `nativeFreeFrames` (what
  `nativeWrite` can take now), `nativeRingCapacity(handle)` (in frames), `nativeFramesRead`,
  `nativeUnderrunFrames` (the callback's silence so far, a pause's and
  a flush's included; `:output-real` leaves those out), `nativeStreamFacts(handle, IntArray(5))`, `nativeStreamError`,
  `nativeRaiseError`, `nativeFailNextCall`, `nativeStop` and `nativeClose` (closes the stream and frees the engine). Counts
  are in frames. Every call for one handle comes from the same render thread.
- **The package-name coupling.** The JNI symbols are `Java_net_sigmabeta_sage_audio_output_real_NativeAudio_*`,
  so they embed the Kotlin package and name of `:output-real`'s `NativeAudio` object. Moving or renaming
  that object or one of its functions fails at run time with `UnsatisfiedLinkError`; change both
  sides together.
- **ABIs.** `arm64-v8a`, `armeabi-v7a` and `x86_64`. `armeabi-v7a` is there for phones whose system is
  32-bit only; the emulator images are `x86_64`.
- **Namespace.** `net.sigmabeta.sage.common.audio.output.android`: AGP rejects `native` (a Java
  keyword) as a namespace segment, though the Gradle path keeps it.

## Using it

Nothing calls this module directly. An app depends on `:common:audio:output-real`, which brings it
in at run time for Android:

```kotlin
// :common:audio:output-real's build.gradle.kts, inside kotlin { sourceSets { } }
named("androidMain") {
    dependencies {
        runtimeOnly(projects.common.audio.outputNative)
    }
}
```

On a machine with no Android SDK, a build passes `-Psage.android.skipNative=true` to configure without this
module's native build, which leaves `libsage_audio_output.so` out of any APK built that way; never ship such an APK.

## Module facts

- **Plugin:** `sage.android.native` (NDK 29.0.14206865, CMake 3.22.1, prefab, `c++_shared`)
- **Targets:** Android only, `arm64-v8a`, `armeabi-v7a` and `x86_64`
- **Source sets:** `src/main/cpp` (C++ only)
- **Dependencies:** Oboe (`com.google.oboe:oboe`, `implementation`, prefab)
- **SAGE dependencies:** none (leaf)
- **Tests:** none here; `:common:audio:output-real`'s device test exercises the library on a phone.
