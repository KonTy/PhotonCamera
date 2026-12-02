#include <jni.h>

extern "C" JNIEXPORT jstring JNICALL
Java_com_particlesdevs_photoncamera_processing_PanoramaNative_stitch(
        JNIEnv* env, jclass,
        jobjectArray, jlongArray, jdoubleArray, jdoubleArray, jdoubleArray,
        jdouble, jstring, jintArray, jintArray, jintArray dimensions) {
    jint zero[] = {0, 0};
    if (dimensions != nullptr) env->SetIntArrayRegion(dimensions, 0, 2, zero);
    return env->NewStringUTF("Panorama stitching is unavailable on this 32-bit ABI");
}
