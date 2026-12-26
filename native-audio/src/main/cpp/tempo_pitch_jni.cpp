/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

#include "tempo_pitch_engine.h"

#include <jni.h>

#include <algorithm>
#include <cstdint>
#include <exception>

namespace {
using zeromix::TempoPitchChain;

TempoPitchChain* fromHandle(jlong handle) {
    return reinterpret_cast<TempoPitchChain*>(static_cast<std::uintptr_t>(handle));
}

// Returns null unless [offset, offset + frames) lies inside the direct buffer.
std::uint8_t* audioAt(JNIEnv* env, jobject buffer, jint offset, jint frames, std::size_t frameBytes) {
    if (!buffer || offset < 0 || frames <= 0) return nullptr;
    auto* base = static_cast<std::uint8_t*>(env->GetDirectBufferAddress(buffer));
    const jlong capacity = env->GetDirectBufferCapacity(buffer);
    if (!base || static_cast<jlong>(offset) + static_cast<jlong>(frames) * static_cast<jlong>(frameBytes) > capacity) {
        return nullptr;
    }
    return base + offset;
}

std::size_t frameSize(const TempoPitchChain& engine, jboolean isFloat) {
    return static_cast<std::size_t>(engine.channels()) * (isFloat ? sizeof(float) : sizeof(std::int16_t));
}
}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_chromahub_rhythm_nativeaudio_NativeTempoPitch_nativeCreate(JNIEnv*, jclass, jint channels, jint sampleRate) {
    try {
        return static_cast<jlong>(reinterpret_cast<std::uintptr_t>(new TempoPitchChain(channels, sampleRate)));
    } catch (const std::exception&) {
        return 0;
    }
}

JNIEXPORT void JNICALL
Java_chromahub_rhythm_nativeaudio_NativeTempoPitch_nativeDestroy(JNIEnv*, jclass, jlong handle) {
    delete fromHandle(handle);
}

JNIEXPORT void JNICALL
Java_chromahub_rhythm_nativeaudio_NativeTempoPitch_nativeSetParameters(
    JNIEnv*, jclass, jlong handle, jdouble speed, jdouble pitch) {
    if (auto* engine = fromHandle(handle)) engine->setParameters(speed, pitch);
}

JNIEXPORT void JNICALL
Java_chromahub_rhythm_nativeaudio_NativeTempoPitch_nativeReset(JNIEnv*, jclass, jlong handle) {
    if (auto* engine = fromHandle(handle)) engine->reset();
}

JNIEXPORT jint JNICALL
Java_chromahub_rhythm_nativeaudio_NativeTempoPitch_nativeWrite(
    JNIEnv* env, jclass, jlong handle, jobject buffer, jint offset, jint frames, jboolean isFloat) {
    auto* engine = fromHandle(handle);
    if (!engine) return 0;
    const auto* audio = audioAt(env, buffer, offset, frames, frameSize(*engine, isFloat));
    if (!audio) return 0;
    if (isFloat) {
        engine->writeFloat(reinterpret_cast<const float*>(audio), static_cast<std::size_t>(frames));
    } else {
        engine->writeInt16(reinterpret_cast<const std::int16_t*>(audio), static_cast<std::size_t>(frames));
    }
    return frames;
}

JNIEXPORT void JNICALL
Java_chromahub_rhythm_nativeaudio_NativeTempoPitch_nativeEndInput(JNIEnv*, jclass, jlong handle) {
    if (auto* engine = fromHandle(handle)) engine->endInput();
}

JNIEXPORT jint JNICALL
Java_chromahub_rhythm_nativeaudio_NativeTempoPitch_nativeRead(
    JNIEnv* env, jclass, jlong handle, jobject buffer, jint maxFrames, jboolean isFloat) {
    auto* engine = fromHandle(handle);
    if (!engine) return 0;
    auto* audio = audioAt(env, buffer, 0, maxFrames, frameSize(*engine, isFloat));
    if (!audio) return 0;
    const std::size_t frames = isFloat
        ? engine->readFloat(reinterpret_cast<float*>(audio), static_cast<std::size_t>(maxFrames))
        : engine->readInt16(reinterpret_cast<std::int16_t*>(audio), static_cast<std::size_t>(maxFrames));
    return static_cast<jint>(frames);
}

JNIEXPORT jdouble JNICALL
Java_chromahub_rhythm_nativeaudio_NativeTempoPitch_nativeInputPosition(JNIEnv*, jclass, jlong handle) {
    const auto* engine = fromHandle(handle);
    return engine ? engine->inputPosition() : 0.0;
}

}  // extern "C"
