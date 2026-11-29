#include <jni.h>
extern "C" const char* twizted_engine_version();
extern "C" JNIEXPORT jstring JNICALL
Java_com_twizted_studio_MainActivity_nativeEngineVersion(JNIEnv* env, jobject) {
    return env->NewStringUTF(twizted_engine_version());
}
