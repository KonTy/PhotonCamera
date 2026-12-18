#include <jni.h>

#include "panorama_core.h"

#include <android/log.h>

#include <algorithm>
#include <cmath>
#include <string>
#include <vector>

namespace {

using ProgressArray = jintArray;

jstring javaString(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}

std::string jstringValue(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result = chars == nullptr ? std::string() : std::string(chars);
    if (chars != nullptr) env->ReleaseStringUTFChars(value, chars);
    return result;
}

bool cancelled(JNIEnv* env, jintArray cancel) {
    if (cancel == nullptr) return false;
    jint value = 0;
    env->GetIntArrayRegion(cancel, 0, 1, &value);
    return value != 0;
}

void reportProgress(JNIEnv* env, jintArray progress, jint value) {
    if (progress != nullptr) env->SetIntArrayRegion(progress, 0, 1, &value);
}

jstring fail(JNIEnv* env, const std::string& detail) {
    return javaString(env, detail);
}

}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_particlesdevs_photoncamera_processing_PanoramaNative_stitch(
        JNIEnv* env, jclass,
        jobjectArray sourcePaths, jlongArray timestampsNs,
        jdoubleArray yawDegrees, jdoubleArray pitchDegrees, jdoubleArray rollDegrees,
        jdouble fieldOfViewDegrees, jint sweepAxis, jstring outputPath,
        jintArray progress, jintArray cancel, jintArray dimensions) {
    const jsize frameCount = env->GetArrayLength(sourcePaths);
    if (frameCount < 2 || frameCount > 16)
        return fail(env, "Panorama frame count is outside 2-16");
    if (frameCount != env->GetArrayLength(timestampsNs)
            || frameCount != env->GetArrayLength(yawDegrees)
            || frameCount != env->GetArrayLength(pitchDegrees)
            || frameCount != env->GetArrayLength(rollDegrees))
        return fail(env, "Panorama frame metadata is incomplete");
    if (sweepAxis != 0 && sweepAxis != 1)
        return fail(env, "Panorama sweep axis is invalid");
    if (!std::isfinite(fieldOfViewDegrees) || fieldOfViewDegrees < (sweepAxis == 1 ? 10.0 : 20.0)
            || fieldOfViewDegrees > 120.0)
        return fail(env, "Panorama field of view is invalid");

    if (sweepAxis != 0 && sweepAxis != 1)
        return fail(env, "Panorama sweep axis is invalid");

    std::vector<std::string> sources;
    sources.reserve(static_cast<size_t>(frameCount));
    for (jsize index = 0; index < frameCount; ++index) {
        const auto path = static_cast<jstring>(env->GetObjectArrayElement(sourcePaths, index));
        sources.push_back(jstringValue(env, path));
        env->DeleteLocalRef(path);
    }
    std::vector<jdouble> yaw(static_cast<size_t>(frameCount));
    env->GetDoubleArrayRegion(yawDegrees, 0, frameCount, yaw.data());
    std::vector<jdouble> pitch(static_cast<size_t>(frameCount)), roll(static_cast<size_t>(frameCount));
    env->GetDoubleArrayRegion(pitchDegrees, 0, frameCount, pitch.data());
    env->GetDoubleArrayRegion(rollDegrees, 0, frameCount, roll.data());
    int width = 0, height = 0;
    std::string note;
    PanoramaGeometry geometry;
    const std::string error = panoramaStitch(sources, yaw, fieldOfViewDegrees,
            jstringValue(env, outputPath),
            [&](int value) { reportProgress(env, progress, value); },
            [&]() { return cancelled(env, cancel); }, width, height, note, geometry, sweepAxis, pitch, roll);
    if (!note.empty()) __android_log_print(ANDROID_LOG_WARN, "Panorama", "%s", note.c_str());
    if (!error.empty()) {
        __android_log_print(ANDROID_LOG_ERROR, "Panorama", "%s", error.c_str());
        return fail(env, error);
    }
    jint outputSize[] = {width, height, geometry.canvasWidth, geometry.gpanoValid ? 1 : 0,
                         geometry.fullWidth, geometry.fullHeight, geometry.cropLeft, geometry.cropTop,
                         geometry.method};
    const jsize room = std::min<jsize>(9, env->GetArrayLength(dimensions));
    env->SetIntArrayRegion(dimensions, 0, room, outputSize);
    return nullptr;
}
