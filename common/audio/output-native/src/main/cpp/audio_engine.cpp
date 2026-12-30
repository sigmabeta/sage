#include "audio_engine.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>
#include <thread>
#include <utility>

#include <aaudio/AAudio.h>
#include <android/log.h>
#include <oboe/OboeExtensions.h>

namespace sage::audio {
namespace {

constexpr const char *kLogTag = "SageAudioOutput";

/** The longest mixing period of Android's mixer on a device whose own period is shorter. */
constexpr int64_t kMixerMicros = 24'000;
/** Room for the mixer waking late and for the mix itself. */
constexpr int64_t kLateMixMicros = 8'000;
/** What a pause waits at most, however large the device's buffer; a longer period is cut short. */
constexpr int64_t kMaxLastMixMicros = 100'000;
constexpr int64_t kMicrosPerSecond = 1'000'000;
/** What a failed start or pause waits at most for Oboe's error callback, which runs on another thread. */
constexpr int64_t kLateErrorMicros = 50'000;
/** How often either wait looks for a stream error. */
constexpr std::chrono::milliseconds kErrorCheckInterval{4};

}  // namespace

AudioEngine::AudioEngine(const StreamConfig &config)
    : config_(config), channelCount_(config.channelCount), errorState_(std::make_shared<ErrorState>()) {}

AudioEngine::~AudioEngine() { close(); }

oboe::Result AudioEngine::open() {
    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
        ->setFormat(oboe::AudioFormat::Float)
        ->setChannelCount(config_.channelCount)
        ->setSampleRate(config_.sampleRate)
        ->setPerformanceMode(config_.performanceMode == kPerformanceLowLatency ? oboe::PerformanceMode::LowLatency
                                                                               : oboe::PerformanceMode::None)
        // Oboe falls back to a shared stream (and to OpenSL ES below AAudio) on its own.
        ->setSharingMode(config_.sharingMode == kSharingExclusive ? oboe::SharingMode::Exclusive
                                                                  : oboe::SharingMode::Shared)
        ->setUsage(static_cast<oboe::Usage>(config_.usage))
        ->setContentType(static_cast<oboe::ContentType>(config_.contentType))
        // Let Oboe convert when the device wants another format or channel count, so the renderer
        // always produces interleaved floats in the requested layout.
        ->setFormatConversionAllowed(true)
        ->setChannelConversionAllowed(true)
        // With conversion off the stream runs at the requested rate only if the device can.
        ->setSampleRateConversionQuality(config_.sampleRateConversion ? oboe::SampleRateConversionQuality::Medium
                                                                      : oboe::SampleRateConversionQuality::None)
        ->setDataCallback(this)
        ->setErrorCallback(errorState_);

    oboe::Result result = builder.openStream(stream_);
    if (result != oboe::Result::OK) {
        stream_.reset();
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "openStream failed: %s", oboe::convertToText(result));
        return result;
    }
    if (stream_->getChannelCount() != config_.channelCount) {
        // The ring and the callback assume the requested layout; refuse anything else.
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "openStream granted %d channels, not %d",
                            stream_->getChannelCount(), config_.channelCount);
        close();
        return oboe::Result::ErrorInvalidFormat;
    }
    lastMixMicros_ = lastMixMicros();
    return result;
}

oboe::Result AudioEngine::start() {
    if (!stream_) return oboe::Result::ErrorClosed;
    oboe::Result result = takeCallFailure();
    if (result == oboe::Result::OK) result = stream_->requestStart();
    if (result != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "requestStart failed: %s", oboe::convertToText(result));
        settleError(result);
    }
    return result;
}

oboe::Result AudioEngine::pause() {
    if (!stream_) return oboe::Result::ErrorClosed;
    oboe::Result result = takeCallFailure();
    if (result == oboe::Result::OK) result = stream_->requestPause();
    if (result != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "requestPause failed: %s", oboe::convertToText(result));
        settleError(result);
        return result;
    }
    // A failed stream plays nothing more, and its listener is told only after this returns.
    awaitError(lastMixMicros_);
    return result;
}

int64_t AudioEngine::lastMixMicros() const {
    // OpenSL ES settles its count in requestPause().
    if (!stream_->usesAAudio()) return 0;
    auto *handle = static_cast<AAudioStream *>(stream_->getUnderlyingStream());
    // Closed already, so there is nothing to ask: the shortest wait is the safe answer.
    if (handle == nullptr) return kMixerMicros + kLateMixMicros;
    // AAudio pauses an MMAP stream before the call returns, a shared one that its service mixes included.
    const bool isMMap = oboe::OboeExtensions::isMMapUsed(stream_.get());
    // The rate the buffer's frames are counted at: the device's where Oboe resamples, else the stream's.
    const int64_t rate = std::max(AAudioStream_getSampleRate(handle), 1);
    const int64_t halfBufferMicros = stream_->getBufferSizeInFrames() * kMicrosPerSecond / rate / 2;
    const int64_t micros =
        isMMap ? 0 : std::min(std::max(halfBufferMicros, kMixerMicros) + kLateMixMicros, kMaxLastMixMicros);
    __android_log_print(ANDROID_LOG_INFO, kLogTag,
                        "opened: performance=%s sharing=%s mmap=%d buffer=%d frames at %lld Hz, burst=%d, "
                        "a pause waits %lld us",
                        oboe::convertToText(stream_->getPerformanceMode()),
                        oboe::convertToText(stream_->getSharingMode()), isMMap ? 1 : 0,
                        stream_->getBufferSizeInFrames(), static_cast<long long>(rate),
                        stream_->getFramesPerBurst(), static_cast<long long>(micros));
    return micros;
}

void AudioEngine::settleError(oboe::Result result) {
    switch (result) {
        case oboe::Result::ErrorDisconnected:
            errorState_->record(result);
            break;
        case oboe::Result::ErrorClosed:
        case oboe::Result::ErrorInvalidState:
        case oboe::Result::ErrorInvalidHandle:
            awaitError(kLateErrorMicros);
            break;
        default:
            break;
    }
}

void AudioEngine::awaitError(int64_t micros) const {
    const auto until = std::chrono::steady_clock::now() + std::chrono::microseconds(micros);
    while (streamError() == 0) {
        const auto left = until - std::chrono::steady_clock::now();
        if (left <= std::chrono::steady_clock::duration::zero()) return;
        std::this_thread::sleep_for(std::min<std::chrono::steady_clock::duration>(left, kErrorCheckInterval));
    }
}

void AudioEngine::stop() {
    if (stream_) stream_->requestStop();
}

void AudioEngine::close() {
    if (!stream_) return;
    // close() stops the stream and returns only once the data callback can no longer run, so the
    // engine may be deleted afterwards.
    stream_->close();
    stream_.reset();
}

int64_t AudioEngine::framesRead() const {
    if (!stream_) return 0;
    const int64_t frames = stream_->getFramesRead();
    return frames < 0 ? 0 : frames;
}

void AudioEngine::facts(int32_t out[kFactCount]) const {
    if (!stream_) {
        out[0] = config_.performanceMode;
        out[1] = config_.sharingMode;
        out[2] = 0;
        out[3] = kNoLatency;
        out[4] = channelCount_;
        return;
    }
    out[0] = stream_->getPerformanceMode() == oboe::PerformanceMode::LowLatency ? kPerformanceLowLatency
                                                                               : kPerformanceNone;
    out[1] = stream_->getSharingMode() == oboe::SharingMode::Exclusive ? kSharingExclusive : kSharingShared;
    out[2] = stream_->getFramesPerBurst();
    // Only AAudio streams report latency; OpenSL ES returns an error here.
    const oboe::ResultWithValue<double> latency = stream_->calculateLatencyMillis();
    out[3] = latency ? static_cast<int32_t>(std::lround(latency.value())) : kNoLatency;
    out[4] = channelCount_;
}

void AudioEngine::raiseError(int32_t error, int32_t delayMillis) {
    std::shared_ptr<ErrorState> state = errorState_;
    std::thread thread([state, error, delayMillis] {
        if (delayMillis > 0) std::this_thread::sleep_for(std::chrono::milliseconds(delayMillis));
        state->onErrorBeforeClose(nullptr, static_cast<oboe::Result>(error));
    });
    // A delayed one holds the state, not the engine, so it may outlive the stream.
    if (delayMillis > 0) {
        thread.detach();
    } else {
        thread.join();
    }
}

oboe::Result AudioEngine::takeCallFailure() {
    const CallFailure failure = std::exchange(callFailure_, {});
    if (failure.error != 0) raiseError(failure.error, failure.delayMillis);
    return static_cast<oboe::Result>(failure.result);
}

oboe::DataCallbackResult AudioEngine::onAudioReady(oboe::AudioStream * /*stream*/, void *audioData,
                                                   int32_t numFrames) {
    auto *output = static_cast<float *>(audioData);
    const size_t samples = numFrames > 0 ? static_cast<size_t>(numFrames) * static_cast<size_t>(channelCount_) : 0;
    const size_t copied = ring_.read(output, samples);
    if (copied < samples) {
        // Underrun: the render thread fell behind, so play silence rather than wait.
        std::memset(output + copied, 0, (samples - copied) * sizeof(float));
        underrunFrames_.fetch_add(static_cast<int64_t>((samples - copied) / static_cast<size_t>(channelCount_)),
                                  std::memory_order_relaxed);
    }
    return oboe::DataCallbackResult::Continue;
}

void AudioEngine::ErrorState::onErrorBeforeClose(oboe::AudioStream * /*stream*/, oboe::Result error) {
    // Oboe's error thread: record the error for the render thread, which owns every other call.
    record(error);
    __android_log_print(ANDROID_LOG_WARN, kLogTag, "stream error: %s", oboe::convertToText(error));
}

void AudioEngine::ErrorState::onErrorAfterClose(oboe::AudioStream * /*stream*/, oboe::Result error) {
    // Oboe has already closed the stream (for example on a device disconnect). It stays silent until
    // the output is stopped and started again, which opens a new stream.
    __android_log_print(ANDROID_LOG_WARN, kLogTag, "stream closed after error: %s", oboe::convertToText(error));
}

void AudioEngine::ErrorState::record(oboe::Result error) {
    if (error == oboe::Result::OK) return;
    if (error == oboe::Result::ErrorDisconnected) {
        error_.store(static_cast<int32_t>(error), std::memory_order_release);
        return;
    }
    int32_t none = 0;
    error_.compare_exchange_strong(none, static_cast<int32_t>(error), std::memory_order_acq_rel);
}

}  // namespace sage::audio
