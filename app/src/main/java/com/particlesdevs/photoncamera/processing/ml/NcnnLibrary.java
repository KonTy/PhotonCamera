package com.particlesdevs.photoncamera.processing.ml;

import com.particlesdevs.photoncamera.util.Log;

/** Loads the shared ncnn JNI library once; a failure leaves the models not ready instead of crashing. */
final class NcnnLibrary {
    private static boolean loaded;

    static synchronized void load() {
        if (loaded) return;
        try {
            System.loadLibrary("ncnnMl");
            loaded = true;
        } catch (UnsatisfiedLinkError error) {
            Log.e("NcnnLibrary", "ncnnMl is unavailable", error);
        }
    }

    private NcnnLibrary() {
    }
}
