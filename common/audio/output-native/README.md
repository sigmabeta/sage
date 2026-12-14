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
| `CMakeLists.txt` | The `sage_audio_output` shared library, C++17, `-Wall -Wextra -Werror`, `find_package(oboe REQUIRED CONFIG)`, linked to `oboe::oboe` and `log`. |
| `spsc_float_ring.h` | `SpscFloatRing<Capacity>`: a lock-free single-producer/single-consumer ring of mono floats. |
| `audio_engine.h` / `.cpp` | `AudioEngine`: one Oboe output stream, its ring, the data callback and an error callback. |
| `jni_bridge.cpp` | The JNI functions behind `:output-real`'s `NativeAudio` object. |

## Behaviour to know

- **The ring.** 8192 mono float frames (about 170 ms at 48 kHz), a power of two so a counter maps to
  a slot with a mask. The two sides coordinate through two monotonic 64-bit counters, each on its own
  cache line: the writer owns one, the reader the other, and each publishes with a release store and
  reads the other with an acquire load. The storage is a fixed array inside the engine, so neither
  side allocates. The render thread keeps only a few milliseconds queued; the rest is slack.
- **The audio callback.** Oboe's data callback only copies from the ring into Oboe's buffer and pads
  with silence when the ring runs short (an underrun). It never locks, allocates, logs or calls into
  the JVM. All rendering happens on `:output-real`'s render thread.
- **The Oboe stream.** Output, `Float`, mono, the requested sample rate,
  `PerformanceMode::LowLatency`, `SharingMode::Exclusive`. Oboe falls back to a shared stream, and to
  OpenSL ES on devices without AAudio, by itself. Format, channel and sample-rate conversion are
  allowed (resampler quality `Medium`), so the stream always takes mono floats at the requested rate
  even when the device runs at another one.
- **The clock and the facts.** Frames read come from the stream's `getFramesRead()` (Oboe scales it
  to the requested rate when it resamples). The facts are the stream's granted performance and
  sharing modes, `getFramesPerBurst()`, and `calculateLatencyMillis()` rounded to whole
  milliseconds; OpenSL ES streams report no latency.
- **Errors.** The error callback logs to logcat under the tag `SageAudioOutput`. After an error such
  as a device disconnect Oboe has already closed the stream, which stays silent until `:output-real` is
  stopped and started again. The callback is held through a `shared_ptr`, so Oboe's error thread can
  outlive the engine. A failed open or start throws `IllegalStateException` into Kotlin with Oboe's
  reason.
- **The JNI surface.** `nativeOpen(sampleRate): Long` (the engine handle), `nativeStart`,
  `nativeWrite(handle, frames, count): Int` (copies straight into the ring with
  `GetFloatArrayRegion`, returns how many fitted; a count that is not positive or exceeds the array
  writes nothing and returns 0), `nativeQueuedFrames`, `nativeRingCapacity`,
  `nativeFramesRead`, `nativeStreamFacts(handle, IntArray(4))`, `nativeStop` and `nativeClose` (closes
  the stream and frees the engine). Every call for one handle comes from the same render thread.
- **The package-name coupling.** The JNI symbols are `Java_net_sigmabeta_sage_audio_output_real_NativeAudio_*`,
  so they embed the Kotlin package and name of `:output-real`'s `NativeAudio` object. Moving or renaming
  that object or one of its functions fails at run time with `UnsatisfiedLinkError`; change both
  sides together.
- **ABIs.** `arm64-v8a` and `x86_64` only: every device the low-latency path targets ships a 64-bit
  ABI, and the emulator images are `x86_64`. A consumer that needs 32-bit devices adds their ABIs to
  this module's `abiFilters`.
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

## Module facts

- **Plugin:** `sage.android.native` (NDK 29.0.14206865, CMake 3.22.1, prefab, `c++_shared`)
- **Targets:** Android only, `arm64-v8a` and `x86_64`
- **Source sets:** `src/main/cpp` (C++ only)
- **Dependencies:** Oboe (`com.google.oboe:oboe`, `implementation`, prefab)
- **SAGE dependencies:** none (leaf)
- **Tests:** none here; `:common:audio:output-real`'s device test exercises the library on a phone.
