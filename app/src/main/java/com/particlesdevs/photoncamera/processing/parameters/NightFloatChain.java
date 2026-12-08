package com.particlesdevs.photoncamera.processing.parameters;

import android.graphics.Bitmap;
import android.os.Build;

import java.nio.IntBuffer;

/**
 * Native 10-bit Night path: starts from the GL RGB10_A2 render, runs the unchanged 8-bit cleanup for its
 * decisions and spatial stages, and composes the output from the float tone replay plus the 8-bit delta.
 * Runs only with Experimental tuning and 10-bit HEIC; the 8-bit path is untouched otherwise.
 */
public final class NightFloatChain {
    public static final class Result {
        public final Bitmap bitmap;
        public final NightOutputCleanup.Stats stats;

        Result(Bitmap bitmap, NightOutputCleanup.Stats stats) {
            this.bitmap = bitmap;
            this.stats = stats;
        }
    }

    private static volatile boolean lastRan;

    private NightFloatChain() {}

    /** True only when the last Night encode input really came from the float tap. */
    public static boolean lastRan() {
        return lastRan;
    }

    public static void reset() {
        lastRan = false;
    }

    public static boolean planned(boolean heic, boolean tenBitAvailable) {
        return heic && tenBitAvailable && Build.VERSION.SDK_INT >= 33 && NightHandheldPolicy.experimental();
    }

    /** {@code src} must be RGBA_1010102; it is recycled. */
    public static Result process(Bitmap src, boolean downscale, boolean aiDenoise,
                                 NightOutputCleanup.PostLiftDenoiser hook) {
        int w = src.getWidth(), h = src.getHeight();
        int[] words = new int[w * h];
        src.copyPixelsToBuffer(IntBuffer.wrap(words));
        src.recycle();
        float[] f = NightFloatTone.unpack10(words, w * h);
        words = null;
        if (downscale) {
            f = NightFloatTone.box2x(f, w, h);
            w /= 2;
            h /= 2;
        }
        int n = w * h;
        int[] px = NightFloatTone.quantize8(f, n);
        if (!aiDenoise) {
            int[] before = px.clone();
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            b.setPixels(px, 0, w, 0, 0, w, h);
            Bitmap d = NightChromaDenoise.apply(b);
            if (d != b) b.recycle();
            d.getPixels(px, 0, w, 0, 0, w, h);
            d.recycle();
            NightFloatTone.addDelta(f, before, px, n);
        }
        NightFloatTone tone = new NightFloatTone();
        NightOutputCleanup.Stats stats = NightOutputCleanup.apply(px, w, h, hook, tone);
        int[] codes = tone.compose(f, stats.pre8, px, w, h);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.RGBA_1010102);
        out.copyPixelsFromBuffer(IntBuffer.wrap(codes));
        lastRan = true;
        return new Result(out, stats);
    }
}
