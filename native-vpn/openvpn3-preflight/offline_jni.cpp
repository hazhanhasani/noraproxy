// CI-exclusive JNI entry point. No user-controlled profiles, connect, or I/O exported.
#include <jni.h>
#include "offline_profiles.hpp"

extern "C" JNIEXPORT jint JNICALL
Java_nora_qa_NoraOpenVpnOfflineProbe_evaluateSyntheticProfiles(JNIEnv *, jclass) {
    try { return static_cast<jint>(evaluateSyntheticProfiles()); }
    catch (...) { return -1; }
}
