// The JNI surface of :common:audio:output-real's Android output.
//
// Coupling: these symbol names embed the Kotlin class that declares the `external` functions,
// `net.sigmabeta.sage.audio.output.real.NativeAudio` (an `object`, so each function receives the
// object instance as `thiz`). Renaming or moving that object, or any of its functions, breaks the
// link at run time with UnsatisfiedLinkError; change both sides together.
//
// The handle is an AudioEngine pointer. It never leaves the Kotlin class that owns the stream, and
// every call for one handle comes from the same render thread.

#include <jni.h>

#include <cstdint>
#include <cstdio>
#include <new>

#include <oboe/Oboe.h>

#include "audio_engine.h"

using sage::audio::AudioEngine;
using sage::audio::StreamConfig;

namespace {

AudioEngine *engineFrom(jlong handle) { return reinterpret_cast<AudioEngine *>(static_cast<intptr_t>(handle)); }

void throwIllegalState(JNIEnv *env, const char *what, oboe::Result result) {
    jclass type = env->FindClass("java/lang/IllegalStateException");
    if (type == nullptr) return;  // FindClass already threw.
    char message[160];
    snprintf(message, sizeof(message), "%s: %s", what, oboe::convertToText(result));
    env->ThrowNew(type, message);
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeOpen(JNIEnv *env, jobject /*thiz*/, jint sampleRate,
                                                                jintArray config) {
    if (config == nullptr || env->GetArrayLength(config) < StreamConfig::kConfigCount) {
        throwIllegalState(env, "The stream config is too short", oboe::Result::ErrorIllegalArgument);
        return 0;
    }
    jint codes[StreamConfig::kConfigCount];
    env->GetIntArrayRegion(config, 0, StreamConfig::kConfigCount, codes);
    const StreamConfig streamConfig{
        sampleRate,
        codes[StreamConfig::kChannelCount],
        codes[StreamConfig::kPerformanceMode],
        codes[StreamConfig::kSharingMode],
        codes[StreamConfig::kUsage],
        codes[StreamConfig::kContentType],
        codes[StreamConfig::kSampleRateConversion] != 0,
    };
    if (streamConfig.channelCount < 1) {
        throwIllegalState(env, "The channel count must be positive", oboe::Result::ErrorIllegalArgument);
        return 0;
    }
    auto *engine = new (std::nothrow) AudioEngine(streamConfig);
    if (engine == nullptr) {
        throwIllegalState(env, "Could not allocate the audio engine", oboe::Result::ErrorNoMemory);
        return 0;
    }
    const oboe::Result result = engine->open();
    if (result != oboe::Result::OK) {
        delete engine;
        throwIllegalState(env, "Could not open the audio stream", result);
        return 0;
    }
    return static_cast<jlong>(reinterpret_cast<intptr_t>(engine));
}

JNIEXPORT void JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeStart(JNIEnv *env, jobject /*thiz*/, jlong handle) {
    const oboe::Result result = engineFrom(handle)->start();
    if (result != oboe::Result::OK) throwIllegalState(env, "Could not start the audio stream", result);
}

JNIEXPORT void JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativePause(JNIEnv *env, jobject /*thiz*/, jlong handle) {
    const oboe::Result result = engineFrom(handle)->pause();
    if (result != oboe::Result::OK) throwIllegalState(env, "Could not pause the audio stream", result);
}

JNIEXPORT void JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeFlush(JNIEnv * /*env*/, jobject /*thiz*/, jlong handle) {
    engineFrom(handle)->flush();
}

JNIEXPORT jint JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeWrite(JNIEnv *env, jobject /*thiz*/, jlong handle,
                                                                 jfloatArray frames, jint count) {
    AudioEngine *engine = engineFrom(handle);
    const jlong channels = engine->channelCount();
    // A count outside the array would make GetFloatArrayRegion throw, leaving a JNI exception pending
    // after the ring had already advanced over unwritten slots. Refuse it: write nothing, return 0.
    if (count <= 0 || frames == nullptr || static_cast<jlong>(count) * channels > env->GetArrayLength(frames)) {
        return 0;
    }
    // GetFloatArrayRegion copies straight into the ring's slots: no intermediate buffer.
    const size_t written = engine->ring().write(
        static_cast<size_t>(count) * static_cast<size_t>(channels), static_cast<size_t>(channels),
        [env, frames](float *destination, size_t offset, size_t length) {
            env->GetFloatArrayRegion(frames, static_cast<jsize>(offset), static_cast<jsize>(length), destination);
        });
    return static_cast<jint>(written / static_cast<size_t>(channels));
}

JNIEXPORT jint JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeQueuedFrames(JNIEnv * /*env*/, jobject /*thiz*/,
                                                                        jlong handle) {
    AudioEngine *engine = engineFrom(handle);
    return static_cast<jint>(engine->ring().queued() / static_cast<size_t>(engine->channelCount()));
}

JNIEXPORT jint JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeFreeFrames(JNIEnv * /*env*/, jobject /*thiz*/,
                                                                      jlong handle) {
    AudioEngine *engine = engineFrom(handle);
    return static_cast<jint>(engine->ring().space() / static_cast<size_t>(engine->channelCount()));
}

JNIEXPORT jint JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeRingCapacity(JNIEnv * /*env*/, jobject /*thiz*/,
                                                                        jlong handle) {
    return static_cast<jint>(AudioEngine::Ring::kCapacity / static_cast<size_t>(engineFrom(handle)->channelCount()));
}

JNIEXPORT jlong JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeFramesRead(JNIEnv * /*env*/, jobject /*thiz*/,
                                                                      jlong handle) {
    return static_cast<jlong>(engineFrom(handle)->framesRead());
}

JNIEXPORT jlong JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeUnderrunFrames(JNIEnv * /*env*/, jobject /*thiz*/,
                                                                          jlong handle) {
    return static_cast<jlong>(engineFrom(handle)->underrunFrames());
}

JNIEXPORT void JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeStreamFacts(JNIEnv *env, jobject /*thiz*/, jlong handle,
                                                                       jintArray out) {
    if (out == nullptr || env->GetArrayLength(out) < AudioEngine::kFactCount) return;
    jint facts[AudioEngine::kFactCount];
    engineFrom(handle)->facts(facts);
    env->SetIntArrayRegion(out, 0, AudioEngine::kFactCount, facts);
}

JNIEXPORT jint JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeStreamError(JNIEnv * /*env*/, jobject /*thiz*/,
                                                                       jlong handle) {
    return static_cast<jint>(engineFrom(handle)->streamError());
}

JNIEXPORT void JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeRaiseError(JNIEnv * /*env*/, jobject /*thiz*/,
                                                                      jlong handle, jint error, jint delayMillis) {
    engineFrom(handle)->raiseError(error, delayMillis);
}

JNIEXPORT void JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeFailNextCall(JNIEnv * /*env*/, jobject /*thiz*/,
                                                                        jlong handle, jint result, jint error,
                                                                        jint delayMillis) {
    engineFrom(handle)->failNextCall(result, error, delayMillis);
}

JNIEXPORT void JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeStop(JNIEnv * /*env*/, jobject /*thiz*/, jlong handle) {
    engineFrom(handle)->stop();
}

JNIEXPORT void JNICALL
Java_net_sigmabeta_sage_audio_output_real_NativeAudio_nativeClose(JNIEnv * /*env*/, jobject /*thiz*/, jlong handle) {
    // The destructor closes the stream before freeing the engine.
    delete engineFrom(handle);
}

}  // extern "C"
