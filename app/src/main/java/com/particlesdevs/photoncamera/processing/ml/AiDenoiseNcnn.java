package com.particlesdevs.photoncamera.processing.ml;

import android.content.res.AssetManager;

import java.nio.FloatBuffer;

/** JNI wrapper for the bundled NAFNet-SIDD denoiser (ncnn, Vulkan when available). */
public final class AiDenoiseNcnn implements AiDenoiseTiler.TileModel, AutoCloseable {
    public static final String MODEL_NAME = "nafnet_sidd32";
    private static final String MODEL_PARAM = "models/nafnet_sidd32.ncnn.param";

    static {
        System.loadLibrary("ncnnMl");
    }

    private long handle;

    private AiDenoiseNcnn(long handle) {
        this.handle = handle;
    }

    /** @return the loaded model, or null if the model could not be loaded. */
    public static AiDenoiseNcnn load(AssetManager assets, boolean useGpu) {
        try {
            long h = nativeCreate(assets, MODEL_PARAM, useGpu);
            return h == 0 ? null : new AiDenoiseNcnn(h);
        } catch (Throwable t) {
            return null;
        }
    }

    public boolean isGpu() {
        return handle != 0 && nativeBackend(handle) == 1;
    }

    @Override
    public boolean run(FloatBuffer in, FloatBuffer out, int tile) {
        return handle != 0 && nativeRun(handle, in, out, tile);
    }

    @Override
    public void close() {
        if (handle != 0) nativeDestroy(handle);
        handle = 0;
    }

    private static native long nativeCreate(AssetManager mgr, String paramPath, boolean useGpu);

    private static native int nativeBackend(long handle);

    private static native boolean nativeRun(long handle, java.nio.Buffer in, java.nio.Buffer out, int tile);

    private static native void nativeDestroy(long handle);
}
