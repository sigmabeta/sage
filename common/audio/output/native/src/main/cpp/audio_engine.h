#pragma once

#include <atomic>
#include <cstdint>
#include <memory>

#include <oboe/Oboe.h>

#include "spsc_float_ring.h"

namespace sage::audio {

/**
 * One Oboe output stream (mono float, low latency, exclusive where the device grants it) and the
 * ring that feeds it.
 *
 * The render thread is the only caller of every method except onAudioReady, which Oboe calls on its
 * own real-time thread. That callback only copies from the ring and pads with silence on an
 * underrun: no locks, no allocation, no logging, no JNI.
 */
class AudioEngine : public oboe::AudioStreamDataCallback {
public:
    /**
     * 8192 frames: about 170 ms at 48 kHz. The render thread keeps only a few milliseconds queued,
     * so the ring is never the limit; the spare room absorbs a render thread that briefly runs ahead.
     */
    using Ring = SpscFloatRing<8192>;

    /** Stream-fact codes shared with the Kotlin side. */
    static constexpr int32_t kPerformanceLowLatency = 0;
    static constexpr int32_t kPerformanceNone = 1;
    static constexpr int32_t kSharingExclusive = 0;
    static constexpr int32_t kSharingShared = 1;
    static constexpr int32_t kNoLatency = -1;

    explicit AudioEngine(int32_t sampleRate);
    ~AudioEngine() override;

    AudioEngine(const AudioEngine &) = delete;
    AudioEngine &operator=(const AudioEngine &) = delete;

    /** Opens the stream. On failure the engine stays closed and the result says why. */
    oboe::Result open();

    oboe::Result start();

    /** Stops the stream; harmless when it was never started or Oboe already closed it. */
    void stop();

    /** Closes the stream; harmless when already closed. */
    void close();

    Ring &ring() { return ring_; }

    /** Frames the stream has consumed from this engine, at the requested sample rate. */
    int64_t framesRead() const;

    /**
     * Writes the stream's facts into `out`: performance mode, sharing mode, frames per burst and the
     * latency in milliseconds (kNoLatency when the platform reports none).
     */
    void facts(int32_t out[4]) const;

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream *stream, void *audioData, int32_t numFrames) override;

private:
    /**
     * Logs a stream error. Held by the stream through a shared_ptr, so Oboe's error thread can
     * outlive the engine safely after a disconnect.
     */
    class ErrorLogger : public oboe::AudioStreamErrorCallback {
    public:
        void onErrorAfterClose(oboe::AudioStream *stream, oboe::Result error) override;
    };

    const int32_t sampleRate_;
    std::shared_ptr<oboe::AudioStream> stream_;
    std::shared_ptr<ErrorLogger> errorLogger_;
    Ring ring_;
};

}  // namespace sage::audio
