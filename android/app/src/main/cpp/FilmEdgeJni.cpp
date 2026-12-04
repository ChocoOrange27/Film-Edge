// JNI entry points for libfilmedge_native.so. This milestone only proves the
// build chain end to end; the render bridge arrives with the pipeline.
#include <jni.h>
#include <string>

extern "C" {

JNIEXPORT jstring JNICALL
Java_io_github_chocoorange27_filmedge_NativeBridge_nativeVersion(JNIEnv* env, jobject) {
    return env->NewStringUTF("filmedge-native 0.4.0-android");
}

JNIEXPORT jint JNICALL
Java_io_github_chocoorange27_filmedge_NativeBridge_nativeParameterCount(JNIEnv*, jobject) {
    // The overscan parameter block this port shares with the desktop engine.
    return 313;
}

}  // extern "C"
