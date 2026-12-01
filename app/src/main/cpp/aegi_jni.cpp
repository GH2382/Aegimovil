#include "aegi_core.h"
#include <jni.h>
#include <string>

extern "C" JNIEXPORT jstring JNICALL
Java_com_aegimobile_studio_NativeBridge_nativeSummarizeAss(JNIEnv* env, jobject, jstring input) {
    if (input == nullptr) return env->NewStringUTF("dialogue=0;comment=0;playResX=0;playResY=0");
    const char* chars = env->GetStringUTFChars(input, nullptr);
    if (chars == nullptr) return nullptr;
    const auto summary = aegi::summarizeAss(chars);
    env->ReleaseStringUTFChars(input, chars);
    const auto output = aegi::summaryToText(summary);
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_aegimobile_studio_NativeBridge_nativeBuildStatus(JNIEnv* env, jobject) {
    const char* status = "JNI ASS diagnostic core active; player uses the libass Media3 renderer; Automation 4 runtime remains pending";
    return env->NewStringUTF(status);
}
