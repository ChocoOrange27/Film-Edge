// JNI entry points for libfilmedge_native.so. GPL-3.0-or-later.
#include "AndroidRenderer.h"
#include "json.hpp"

#include <jni.h>

#include <string>
#include <vector>

namespace {

filmedge::AndroidRenderer& renderer() {
    static filmedge::AndroidRenderer instance;
    return instance;
}

std::string errorJson(const char* message) {
    spk::Json obj = spk::Json::object();
    obj.set("error", spk::Json(std::string(message ? message : "unknown native error")));
    return obj.dump();
}

std::string toStdString(JNIEnv* env, jstring value) {
    if (!value) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

jstring toJava(JNIEnv* env, const std::string& value) { return env->NewStringUTF(value.c_str()); }

/// Copies a Java byte[] into a vector, or leaves it empty when null.
std::vector<uint8_t> toBytes(JNIEnv* env, jbyteArray array) {
    if (!array) return {};
    const jsize length = env->GetArrayLength(array);
    if (length <= 0) return {};
    std::vector<uint8_t> out;
    out.resize(size_t(length));
    env->GetByteArrayRegion(array, 0, length, reinterpret_cast<jbyte*>(out.data()));
    return out;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_io_github_chocoorange27_filmedge_NativeBridge_nativeVersion(JNIEnv* env, jobject) {
    return toJava(env, "filmedge-native 0.4.0-android");
}

JNIEXPORT jint JNICALL
Java_io_github_chocoorange27_filmedge_NativeBridge_nativeParameterCount(JNIEnv*, jobject) {
    // The overscan parameter block this port shares with the desktop engine.
    return 313;
}

JNIEXPORT jstring JNICALL
Java_io_github_chocoorange27_filmedge_NativeBridge_nativeInit(JNIEnv* env, jobject,
                                                              jstring shaderDir, jstring fontDir) {
    try {
        return toJava(env, renderer().init(toStdString(env, shaderDir), toStdString(env, fontDir)));
    } catch (const std::exception& failure) {
        return toJava(env, errorJson(failure.what()));
    }
}

JNIEXPORT jstring JNICALL
Java_io_github_chocoorange27_filmedge_NativeBridge_nativeRenderBitmap(
    JNIEnv* env, jobject, jstring payloadJson, jbyteArray proxyRgba, jint proxyWidth, jint proxyHeight,
    jobject sourceBitmap, jobject outBitmap, jboolean forceCpu) {
    try {
        return toJava(env, renderer().renderBitmap(env, toStdString(env, payloadJson),
                                                   toBytes(env, proxyRgba), int(proxyWidth), int(proxyHeight),
                                                   sourceBitmap, outBitmap, forceCpu == JNI_TRUE));
    } catch (const std::exception& failure) {
        return toJava(env, errorJson(failure.what()));
    }
}

JNIEXPORT void JNICALL
Java_io_github_chocoorange27_filmedge_NativeBridge_nativeDispose(JNIEnv*, jobject) {
    renderer().dispose();
}

}  // extern "C"
