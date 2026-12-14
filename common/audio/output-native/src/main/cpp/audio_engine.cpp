#include "audio_engine.h"

#include <cmath>
#include <cstring>

#include <android/log.h>

namespace sage::audio {
namespace {

constexpr const char *kLogTag = "SageAudioOutput";

}  // namespace

AudioEngine::AudioEngine(int32_t sampleRate)
    : sampleRate_(sampleRate), errorLogger_(std::make_shared<ErrorLogger>()) {}

AudioEngine::~AudioEngine() { close(); }

oboe::Result AudioEngine::open() {
    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
        ->setFormat(oboe::AudioFormat::Float)
        ->setChannelCount(oboe::ChannelCount::Mono)
        ->setSampleRate(sampleRate_)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        // Oboe falls back to a shared stream (and to OpenSL ES below AAudio) on its own.
        ->setSharingMode(oboe::SharingMode::Exclusive)
        // Let Oboe convert when the device wants another format, channel count or rate, so the
        // renderer always produces mono floats at the requested rate.
        ->setFormatConversionAllowed(true)
        ->setChannelConversionAllowed(true)
        ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
        ->setDataCallback(this)
        ->setErrorCallback(errorLogger_);

    oboe::Result result = builder.openStream(stream_);
    if (result != oboe::Result::OK) {
        stream_.reset();
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "openStream failed: %s", oboe::convertToText(result));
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

void AudioEngine::facts(int32_t out[4]) const {
    if (!stream_) {
        out[0] = kPerformanceLowLatency;
        out[1] = kSharingExclusive;
        out[2] = 0;
        out[3] = kNoLatency;
        return;
    }
    out[0] = stream_->getPerformanceMode() == oboe::PerformanceMode::LowLatency ? kPerformanceLowLatency
                                                                               : kPerformanceNone;
    out[1] = stream_->getSharingMode() == oboe::SharingMode::Exclusive ? kSharingExclusive : kSharingShared;
    out[2] = stream_->getFramesPerBurst();
    // Only AAudio streams report latency; OpenSL ES returns an error here.
    const oboe::ResultWithValue<double> latency = stream_->calculateLatencyMillis();
    out[3] = latency ? static_cast<int32_t>(std::lround(latency.value())) : kNoLatency;
}

oboe::DataCallbackResult AudioEngine::onAudioReady(oboe::AudioStream * /*stream*/, void *audioData,
                                                   int32_t numFrames) {
    auto *output = static_cast<float *>(audioData);
    const size_t frames = numFrames > 0 ? static_cast<size_t>(numFrames) : 0;
    const size_t copied = ring_.read(output, frames);
    if (copied < frames) {
        // Underrun: the render thread fell behind, so play silence rather than wait.
        std::memset(output + copied, 0, (frames - copied) * sizeof(float));
    }
    return oboe::DataCallbackResult::Continue;
}

void AudioEngine::ErrorLogger::onErrorAfterClose(oboe::AudioStream * /*stream*/, oboe::Result error) {
    // Oboe has already closed the stream (for example on a device disconnect). It stays silent until
    // the output is stopped and started again, which opens a new stream.
    __android_log_print(ANDROID_LOG_WARN, kLogTag, "stream closed after error: %s", oboe::convertToText(error));
}

}  // namespace sage::audio
