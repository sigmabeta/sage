#pragma once

#include <atomic>
#include <cstdint>
#include <memory>

#include <oboe/Oboe.h>

#include "spsc_float_ring.h"

namespace sage::audio {

/**
 * How to open the stream: the Kotlin side's options, as plain codes.
 *
 * Kotlin passes everything but the sample rate as one int array in this order; kConfigCount is its
 * length. Usage and content type are the AAudio (and android.media.AudioAttributes) values.
 */
struct StreamConfig {
    static constexpr int32_t kChannelCount = 0;
    static constexpr int32_t kPerformanceMode = 1;
    static constexpr int32_t kSharingMode = 2;
    static constexpr int32_t kUsage = 3;
    static constexpr int32_t kContentType = 4;
    static constexpr int32_t kSampleRateConversion = 5;
    static constexpr int32_t kConfigCount = 6;

    int32_t sampleRate;
    int32_t channelCount;
    int32_t performanceMode;
    int32_t sharingMode;
    int32_t usage;
    int32_t contentType;
    bool sampleRateConversion;
};

/**
 * One Oboe output stream (interleaved float, low latency and exclusive by default) and the ring that
 * feeds it.
 *
 * The render thread is the only caller of every method except onAudioReady, which Oboe calls on its
 * own real-time thread, and the error callback, which Oboe calls on a thread of its own. The data
 * callback only copies from the ring, pads with silence on an underrun and adds that silence to a
 * counter: no locks, no allocation, no logging, no JNI. The error callback only records the error for the render thread to poll.
 */
class AudioEngine : public oboe::AudioStreamDataCallback {
public:
    /**
     * 16384 samples: 8192 stereo frames, about 170 ms at 48 kHz. The render thread keeps a few
     * milliseconds queued, or four bursts where that is more: with the largest ones nearly the whole
     * ring, so it asks space() before it renders.
     */
    using Ring = SpscFloatRing<16384>;

    /** Stream-fact and config codes shared with the Kotlin side. */
    static constexpr int32_t kPerformanceLowLatency = 0;
    static constexpr int32_t kPerformanceNone = 1;
    static constexpr int32_t kSharingExclusive = 0;
    static constexpr int32_t kSharingShared = 1;
    static constexpr int32_t kNoLatency = -1;
    static constexpr int32_t kFactCount = 5;

    explicit AudioEngine(const StreamConfig &config);
    ~AudioEngine() override;

    AudioEngine(const AudioEngine &) = delete;
    AudioEngine &operator=(const AudioEngine &) = delete;

    /** Opens the stream. On failure the engine stays closed and the result says why. */
    oboe::Result open();

    /** Starts the stream, or resumes it after pause(). A failure is settled first: see settleError(). */
    oboe::Result start();

    /**
     * Pauses the stream; the device keeps what it buffered, and the ring keeps its frames. Returns once
     * framesRead() stands still, at most 100 ms later (see lastMixMicros()), or the stream has failed.
     * A failure of the pause itself is settled first: see settleError().
     */
    oboe::Result pause();

    /** Drops every frame in the ring; the stream's next callback plays what is written after it. */
    void flush() { ring_.discard(); }

    /** Stops the stream; harmless when it was never started or Oboe already closed it. */
    void stop();

    /** Closes the stream; harmless when already closed. */
    void close();

    Ring &ring() { return ring_; }

    /** Interleaved samples per frame. */
    int32_t channelCount() const { return channelCount_; }

    /** Frames the stream has consumed from this engine, at the requested sample rate. */
    int64_t framesRead() const;

    /**
     * Frames of silence the callback has played because the ring was empty. Only grows; includes the
     * silence around a pause or a flush, which the render thread knows about and leaves out.
     */
    int64_t underrunFrames() const { return underrunFrames_.load(std::memory_order_relaxed); }

    /**
     * Writes the stream's facts into `out`: performance mode, sharing mode, frames per burst, the
     * latency in milliseconds (kNoLatency when the platform reports none) and the channel count.
     */
    void facts(int32_t out[kFactCount]) const;

    /**
     * The first error Oboe's callback reported for this stream, or a disconnect, which a failed start()
     * or pause() may report too and which replaces any other; 0 (oboe::Result::OK) when none.
     */
    int32_t streamError() const { return errorState_->error(); }

    /**
     * Records `error` from a thread of its own, as Oboe's error callback does: the device test's way
     * to exercise the error path without unplugging anything. With a delay it returns at once and the
     * error follows that much later.
     */
    void raiseError(int32_t error, int32_t delayMillis);

    /**
     * Makes the next start() or pause() fail with `result` instead of asking the stream. Just before it
     * fails it calls raiseError() with `error` and `delayMillis`, unless `error` is 0: without a delay the
     * error is recorded first, with one it follows the failure. A `result` of 0 asks for nothing, whatever
     * `error` is. For the device test too.
     */
    void failNextCall(int32_t result, int32_t error, int32_t delayMillis) {
        callFailure_ = {result, error, delayMillis};
    }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream *stream, void *audioData, int32_t numFrames) override;

private:
    /**
     * Records the first stream error, or a disconnect over any other, for the render thread to poll, and
     * logs it. Held by the stream through a shared_ptr, so Oboe's error thread can outlive the engine
     * safely after a disconnect.
     */
    class ErrorState : public oboe::AudioStreamErrorCallback {
    public:
        void onErrorBeforeClose(oboe::AudioStream *stream, oboe::Result error) override;
        void onErrorAfterClose(oboe::AudioStream *stream, oboe::Result error) override;

        void record(oboe::Result error);
        int32_t error() const { return error_.load(std::memory_order_acquire); }

    private:
        std::atomic<int32_t> error_{0};
    };

    /**
     * Makes streamError() say why a start() or pause() failed with `result`, before the render thread
     * asks. A disconnect is recorded at once: AAudio doesn't call its error callback for one that the call
     * itself returns. Any other failure waits for the callback, at most 50 ms, because it may be a
     * disconnect whose callback is still on its way. The code can't tell: while a device goes away, AAudio
     * passes on whatever its audio service, the audio HAL or the AudioTrack returned (a wrong state, a dead
     * handle, no service, an internal error), and Oboe says closed once it has closed the stream itself.
     */
    void settleError(oboe::Result result);

    /**
     * Waits until the stream has an error, at most `micros`. It touches no Oboe or AAudio stream: an
     * error closes one from Oboe's own thread at any time.
     */
    void awaitError(int64_t micros) const;

    /**
     * How long pause() waits until Android's mixer can no longer take frames from the paused stream,
     * worked out while the stream is open but not started: half the device's buffer, which holds at least
     * two mixing periods, or a usual period if that is more, plus some room. At most 100 ms, and the cap
     * wins: with a mixing period of over 90 ms or so, the last frames may still count after pause() has
     * returned.
     *
     * AAudio returns from a pause at once, but the mixer still fades the stream out over one more
     * period, taken from the device's buffer, and those frames count as read when it does. AAudio's
     * own Paused state can't tell: it is reached as soon as the count stands still between two looks,
     * which may both fall within one period.
     *
     * The answer stays as it was at open(): if Android rebuilds the track on the same device with a
     * longer mixing period, the wait may be too short.
     */
    int64_t lastMixMicros() const;

    /** What failNextCall() asked for; nothing while `result` is 0. */
    struct CallFailure {
        int32_t result = 0;
        int32_t error = 0;
        int32_t delayMillis = 0;
    };

    /** Raises the error and returns the result failNextCall() asked for, once; OK when it asked for nothing. */
    oboe::Result takeCallFailure();

    CallFailure callFailure_;
    const StreamConfig config_;
    /** lastMixMicros() of the open stream; 0 when a pause has nothing to wait for. */
    int64_t lastMixMicros_ = 0;
    int32_t channelCount_;
    std::shared_ptr<oboe::AudioStream> stream_;
    std::shared_ptr<ErrorState> errorState_;
    Ring ring_;
    /** Written by the audio callback only. */
    std::atomic<int64_t> underrunFrames_{0};
};

}  // namespace sage::audio
