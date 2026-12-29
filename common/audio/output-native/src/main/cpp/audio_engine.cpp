#include "audio_engine.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>
#include <thread>

#include <android/log.h>
#include <oboe/OboeExtensions.h>

namespace sage::audio {
namespace {

constexpr const char *kLogTag = "SageAudioOutput";

/** The longest mixing period of Android's mixer on a device whose own period is shorter. */
constexpr int64_t kMixerMicros = 24'000;
/** Room for the mixer waking late and for the mix itself. */
constexpr int64_t kLateMixMicros = 8'000;
/** What a pause waits at most, however large the device's buffer. */
constexpr int64_t kMaxLastMixMicros = 100'000;
constexpr int32_t kUsualDeviceRate = 48'000;
constexpr int64_t kMicrosPerSecond = 1'000'000;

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
    return result;
}

oboe::Result AudioEngine::start() {
    if (!stream_) return oboe::Result::ErrorClosed;
    oboe::Result result = stream_->requestStart();
    if (result != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "requestStart failed: %s", oboe::convertToText(result));
    }
    return result;
}

oboe::Result AudioEngine::pause() {
    if (!stream_) return oboe::Result::ErrorClosed;
    oboe::Result result = stream_->requestPause();
    if (result != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "requestPause failed: %s", oboe::convertToText(result));
        return result;
    }
    awaitLastMix();
    return result;
}

void AudioEngine::awaitLastMix() const {
    // OpenSL ES settles its count in requestPause(), and an MMAP stream has no mixer in between.
    if (!stream_->usesAAudio() || oboe::OboeExtensions::isMMapUsed(stream_.get())) return;
    // The buffer holds at least two periods. Oboe gives its size in frames at the device's rate, which
    // may be higher than the stream's; taking a rate that is too low only waits longer.
    const int64_t rate = std::clamp(stream_->getSampleRate(), 1, kUsualDeviceRate);
    const int64_t halfBufferMicros = stream_->getBufferSizeInFrames() * kMicrosPerSecond / rate / 2;
    const int64_t waitMicros =
        std::min(std::max(halfBufferMicros, kMixerMicros) + kLateMixMicros, kMaxLastMixMicros);
    std::this_thread::sleep_for(std::chrono::microseconds(waitMicros));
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

void AudioEngine::raiseError(int32_t error) {
    std::shared_ptr<ErrorState> state = errorState_;
    std::thread([state, error] { state->onErrorBeforeClose(nullptr, static_cast<oboe::Result>(error)); }).join();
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
    int32_t none = 0;
    error_.compare_exchange_strong(none, static_cast<int32_t>(error), std::memory_order_acq_rel);
}

}  // namespace sage::audio
