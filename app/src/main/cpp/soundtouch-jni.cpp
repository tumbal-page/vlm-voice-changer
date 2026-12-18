#include <jni.h>
#include <stdexcept>

#include "SoundTouch.h"

using soundtouch::SoundTouch;

namespace {

SoundTouch *fromHandle(jlong handle) {
    return reinterpret_cast<SoundTouch *>(handle);
}

void throwRuntime(JNIEnv *env, const char *message) {
    jclass type = env->FindClass("java/lang/RuntimeException");
    if (type != nullptr) env->ThrowNew(type, message);
}

SoundTouch *checked(JNIEnv *env, jlong handle) {
    auto *instance = fromHandle(handle);
    if (instance == nullptr) throwRuntime(env, "SoundTouch is closed");
    return instance;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_vlm_voicechanger_audio_SoundTouch_nativeNew(JNIEnv *env, jclass) {
    try {
        return reinterpret_cast<jlong>(new SoundTouch());
    } catch (const std::exception &error) {
        throwRuntime(env, error.what());
        return 0;
    }
}

JNIEXPORT void JNICALL
Java_com_vlm_voicechanger_audio_SoundTouch_nativeDelete(JNIEnv *, jclass, jlong handle) {
    delete fromHandle(handle);
}

JNIEXPORT void JNICALL
Java_com_vlm_voicechanger_audio_SoundTouch_nativeSetSampleRate(
        JNIEnv *env, jclass, jlong handle, jint sampleRate) {
    auto *instance = checked(env, handle);
    if (instance != nullptr) instance->setSampleRate(static_cast<uint>(sampleRate));
}

JNIEXPORT void JNICALL
Java_com_vlm_voicechanger_audio_SoundTouch_nativeSetChannels(
        JNIEnv *env, jclass, jlong handle, jint channels) {
    auto *instance = checked(env, handle);
    if (instance != nullptr) instance->setChannels(static_cast<uint>(channels));
}

JNIEXPORT void JNICALL
Java_com_vlm_voicechanger_audio_SoundTouch_nativeSetPitchSemiTones(
        JNIEnv *env, jclass, jlong handle, jfloat semiTones) {
    auto *instance = checked(env, handle);
    if (instance != nullptr) instance->setPitchSemiTones(semiTones);
}

JNIEXPORT void JNICALL
Java_com_vlm_voicechanger_audio_SoundTouch_nativePutSamples(
        JNIEnv *env, jclass, jlong handle, jshortArray samples, jint frames) {
    auto *instance = checked(env, handle);
    if (instance == nullptr || env->ExceptionCheck()) return;
    jshort *input = env->GetShortArrayElements(samples, nullptr);
    if (input == nullptr) return;
    try {
        instance->putSamples(reinterpret_cast<soundtouch::SAMPLETYPE *>(input),
                             static_cast<uint>(frames));
    } catch (const std::exception &error) {
        env->ReleaseShortArrayElements(samples, input, JNI_ABORT);
        throwRuntime(env, error.what());
        return;
    }
    env->ReleaseShortArrayElements(samples, input, JNI_ABORT);
}

JNIEXPORT jint JNICALL
Java_com_vlm_voicechanger_audio_SoundTouch_nativeReceiveSamples(
        JNIEnv *env, jclass, jlong handle, jshortArray output, jint maxFrames) {
    auto *instance = checked(env, handle);
    if (instance == nullptr || env->ExceptionCheck()) return 0;
    jshort *buffer = env->GetShortArrayElements(output, nullptr);
    if (buffer == nullptr) return 0;
    uint received = 0;
    try {
        received = instance->receiveSamples(
                reinterpret_cast<soundtouch::SAMPLETYPE *>(buffer),
                static_cast<uint>(maxFrames));
    } catch (const std::exception &error) {
        env->ReleaseShortArrayElements(output, buffer, JNI_ABORT);
        throwRuntime(env, error.what());
        return 0;
    }
    env->ReleaseShortArrayElements(output, buffer, 0);
    return static_cast<jint>(received);
}

} // extern "C"
