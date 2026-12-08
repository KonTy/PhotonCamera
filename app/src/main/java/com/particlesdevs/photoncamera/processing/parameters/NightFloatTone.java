package com.particlesdevs.photoncamera.processing.parameters;

import java.util.stream.IntStream;

/**
 * Float replay of the 8-bit Night tone stages (black point, column band, balance/lift LUT, shadow lift).
 * The 8-bit cleanup records the parameters it chose; {@link #compose} replays them on the float source
 * and adds the 8-bit spatial delta (denoise, impulses, AI, reinject), so shadow gradients keep sub-8-bit
 * precision. Only used for native 10-bit output; the 8-bit path never touches this class.
 * Pixel values are floats on the 0..255 scale.
 */
final class NightFloatTone {
    int[] blackOff;
    float[][] bandOff;
    boolean[] bandOk;
    double[] gain;
    double gamma = 1, stretch = 1;
    boolean lutApplied;
    float[] shadowGrid;
    int shadowGw, shadowGh;
    double shadowGmax = 1;
    boolean ran;

    /** Applies the recorded stages in place to interleaved RGB floats. */
    void replay(float[] rgb, int w, int h) {
        if (blackOff != null) {
            for (int i = 0; i < rgb.length; i++) {
                int c = i % 3, o = blackOff[c];
                if (o > 0) rgb[i] = clamp((rgb[i] - o) * 255f / (255 - o));
            }
        }
        if (bandOff != null) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    if (!bandOk[x]) continue;
                    int i = (y * w + x) * 3;
                    for (int c = 0; c < 3; c++) {
                        float v = rgb[i + c];
                        if (v < NightOutputCleanup.BAND_DARK + NightOutputCleanup.BAND_MAX) {
                            rgb[i + c] = clamp(v - bandOff[c][x]);
                        }
                    }
                }
            }
        }
        if (lutApplied) {
            IntStream.range(0, h).parallel().forEach(y -> {
                for (int i = y * w * 3, e = i + w * 3; i < e; i += 3) {
                    for (int c = 0; c < 3; c++) rgb[i + c] = lut(c, rgb[i + c]);
                }
            });
        }
        if (shadowGrid != null) shadowLift(rgb, w, h);
    }

    float lut(int c, float v) {
        double wt = NightOutputCleanup.smooth((v - NightOutputCleanup.BLACK_PIN) / (2 * NightOutputCleanup.TOE_WIDTH))
                * (1 - NightOutputCleanup.smooth((v - 170) / 70.0));
        double x = Math.min(1.0, v * (1 + (gain[c] - 1) * wt) / 255.0);
        double m = liftF(x, gamma);
        return (float) Math.min(255, m * (1 + (stretch - 1) * NightOutputCleanup.smooth((m - 40) / 100.0)));
    }

    static double liftF(double x, double gamma) {
        double lifted = Math.pow(x, gamma);
        double t = NightOutputCleanup.smooth((x * 255.0 - NightOutputCleanup.BLACK_PIN) / NightOutputCleanup.TOE_WIDTH);
        return 255.0 * (x + (lifted - x) * t);
    }

    private void shadowLift(float[] rgb, int w, int h) {
        final int cell = NightShadowLift.CELL, gw = shadowGw, gh = shadowGh;
        IntStream.range(0, h).parallel().forEach(y -> {
            double fy = (y + 0.5) / cell - 0.5;
            int y0 = (int) Math.floor(fy);
            double ty = fy - y0;
            int ya = Math.max(0, Math.min(gh - 1, y0)), yb = Math.max(0, Math.min(gh - 1, y0 + 1));
            for (int x = 0; x < w; x++) {
                double fx = (x + 0.5) / cell - 0.5;
                int x0 = (int) Math.floor(fx);
                double tx = fx - x0;
                int xa = Math.max(0, Math.min(gw - 1, x0)), xb = Math.max(0, Math.min(gw - 1, x0 + 1));
                double g = (shadowGrid[ya * gw + xa] * (1 - tx) + shadowGrid[ya * gw + xb] * tx) * (1 - ty)
                        + (shadowGrid[yb * gw + xa] * (1 - tx) + shadowGrid[yb * gw + xb] * tx) * ty;
                int i = (y * w + x) * 3;
                double l = (77 * rgb[i] + 150 * rgb[i + 1] + 29 * rgb[i + 2]) / 256.0;
                double k = 1 + (g - 1) * NightOutputCleanup.smooth((l - NightShadowLift.FLOOR) / NightShadowLift.FLOOR_RAMP);
                for (int c = 0; c < 3; c++) rgb[i + c] = (float) Math.min(255, rgb[i + c] * k);
            }
        });
    }

    /**
     * 10-bit codes (0..1023) = replayed float tone + (post8 - pre8), where pre8/post8 are the 8-bit pixels
     * before and after the spatial cleanup stages. Quantized exactly once.
     */
    int[] compose(float[] src, int[] pre8, int[] post8, int w, int h) {
        float[] f = src.clone();
        replay(f, w, h);
        int n = w * h;
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            int a = pre8[i], b = post8[i];
            int packed = 3 << 30;
            for (int c = 0; c < 3; c++) {
                int sh = 16 - 8 * c;
                float v = f[i * 3 + c] + (((b >> sh) & 255) - ((a >> sh) & 255));
                int code = Math.round(clamp(v) * (1023f / 255f));
                packed |= code << (10 * c);
            }
            out[i] = packed;
        }
        return out;
    }

    /** Converts 10-bit RGBA_1010102 words (R low bits) to interleaved floats on 0..255. */
    static float[] unpack10(int[] words, int n) {
        float[] f = new float[n * 3];
        final float k = 255f / 1023f;
        for (int i = 0; i < n; i++) {
            int p = words[i];
            f[i * 3] = (p & 1023) * k;
            f[i * 3 + 1] = ((p >> 10) & 1023) * k;
            f[i * 3 + 2] = ((p >> 20) & 1023) * k;
        }
        return f;
    }

    /** Adds the 8-bit (after - before) change to the float source, e.g. a pre-tone chroma denoise. */
    static void addDelta(float[] f, int[] before, int[] after, int n) {
        for (int i = 0; i < n; i++) {
            int a = before[i], b = after[i];
            for (int c = 0; c < 3; c++) {
                int sh = 16 - 8 * c;
                f[i * 3 + c] = clamp(f[i * 3 + c] + (((b >> sh) & 255) - ((a >> sh) & 255)));
            }
        }
    }

    /** 8-bit ARGB (rounded) view of float RGB. */
    static int[] quantize8(float[] f, int n) {
        int[] px = new int[n];
        for (int i = 0; i < n; i++) {
            px[i] = 0xFF000000 | (Math.round(clamp(f[i * 3])) << 16) | (Math.round(clamp(f[i * 3 + 1])) << 8)
                    | Math.round(clamp(f[i * 3 + 2]));
        }
        return px;
    }

    /** 2x2 box in linear light on float sRGB-coded values; returns (w/2)x(h/2) floats. */
    static float[] box2x(float[] f, int w, int h) {
        int ow = w / 2, oh = h / 2;
        float[] out = new float[ow * oh * 3];
        IntStream.range(0, oh).parallel().forEach(y -> {
            for (int x = 0; x < ow; x++) {
                for (int c = 0; c < 3; c++) {
                    float s = 0;
                    for (int k = 0; k < 4; k++) {
                        s += toLin(f[((2 * y + (k >> 1)) * w + 2 * x + (k & 1)) * 3 + c]);
                    }
                    out[(y * ow + x) * 3 + c] = fromLin(s * 0.25f);
                }
            }
        });
        return out;
    }

    private static final float[] LIN = new float[4097];

    static {
        for (int i = 0; i < LIN.length; i++) {
            double c = i / 4096.0 * (255.0 / 255.0) ;
            LIN[i] = (float) (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
        }
    }

    private static float toLin(float v) {
        float t = Math.max(0f, Math.min(255f, v)) * (4096f / 255f);
        int i = Math.min(4095, (int) t);
        return LIN[i] + (LIN[i + 1] - LIN[i]) * (t - i);
    }

    private static float fromLin(float lin) {
        double v = lin <= 0.0031308 ? lin * 12.92 : 1.055 * Math.pow(lin, 1 / 2.4) - 0.055;
        return (float) (v * 255.0);
    }

    private static float clamp(float v) {
        return v < 0 ? 0 : Math.min(v, 255f);
    }
}
