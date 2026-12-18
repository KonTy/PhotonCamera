package com.particlesdevs.photoncamera.processing.opengl.remosaic;

import com.particlesdevs.photoncamera.processing.MultiCellCfa;
import com.particlesdevs.photoncamera.util.Log;

import java.nio.ShortBuffer;

/** Runs the multi-cell CFA steps on the GPU, falling back to {@link MultiCellCfa} on any failure. */
public final class RemosaicEngine {
    private static final String TAG = "RemosaicEngine";
    public static final String GPU = "gpu", CPU = "cpu";

    private RemosaicEngine() {
    }

    /** @return the engine that produced {@code out}: {@link #GPU} or {@link #CPU}. */
    public static String remosaic(ShortBuffer in, int width, int height, int stride, MultiCellCfa.Stats stats,
                                  int black, int white, ShortBuffer out) {
        try (GpuMultiCellCfa gpu = new GpuMultiCellCfa()) {
            gpu.remosaic(in, width, height, stride, stats, black, white, out);
            Log.d(TAG, "REMOSAIC gpu " + width + "x" + height + " " + gpu.lastTimings());
            return GPU;
        } catch (Throwable e) {
            Log.w(TAG, "GPU remosaic failed, using CPU", e);
        }
        MultiCellCfa.remosaic(in, width, height, stride, stats, black, white, out);
        return CPU;
    }

    /** @return the engine that produced {@code out}: {@link #GPU} or {@link #CPU}. */
    public static String binCells(ShortBuffer in, int width, int height, int stride, MultiCellCfa.Stats stats,
                                  int black, int white, ShortBuffer out) {
        try (GpuMultiCellCfa gpu = new GpuMultiCellCfa()) {
            gpu.binCells(in, width, height, stride, stats, black, white, out);
            Log.d(TAG, "HIRES_BINNED gpu bin " + width + "x" + height + " " + gpu.lastTimings());
            return GPU;
        } catch (Throwable e) {
            Log.w(TAG, "GPU binCells failed, using CPU", e);
        }
        MultiCellCfa.binCells(in, width, height, stride, stats, black, white, out);
        return CPU;
    }
}
