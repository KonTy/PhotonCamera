package com.particlesdevs.photoncamera.processing.parameters;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

/**
 * Removes fixed-pattern warm (and cold) pixels from the merged Night Bayer (normalized fp16) before the GL pipeline.
 * A warm pixel is only a couple of single-frame sigmas high, but after the merge it sits many merged sigmas above its
 * same-colour neighbours and the downstream lift turns it into a bright dot. A pixel is replaced when it deviates from
 * the median of its 8 same-colour neighbours by more than k merged-noise sigmas and its other-colour neighbours are
 * not raised with it (so stars, point lights and thin lines, which span several photosites, are kept).
 */
public final class NightWarmPixelScrub {
    static final float K = 5.0f;          // in units of the measured neighbour-median residual sigma
    static final float ABS_FLOOR = 3e-4f;
    static final float ADJ_FRACTION = 0.3f;
    private static final float[] LUT = new float[65536];
    static {
        for (int i = 0; i < 65536; i++) LUT[i] = NightNoiseProbe.half((short) i);
    }
    private static final int[] DX = {-2, 0, 2, -2, 2, -2, 0, 2}, DY = {-2, -2, -2, 0, 0, 2, 2, 2};
    private static final int[] AX = {-1, 0, 1, -1, 1, -1, 0, 1}, AY = {-1, -1, -1, 0, 0, 1, 1, 1};

    private NightWarmPixelScrub() {}

    private static float v(short[] s, int i) {
        return LUT[s[i] & 0xffff];
    }

    /** Median (lower middle) of the 8 same-colour neighbours of interior pixel i; returns its index in idx[0]. */
    private static float med8(short[] s, int i, int w, float[] tmp, int[] ord) {
        for (int k = 0; k < 8; k++) {
            int j = i + DY[k] * w + DX[k];
            tmp[k] = v(s, j);
            ord[k] = j;
        }
        // insertion sort of 8 values, carrying indices
        for (int a = 1; a < 8; a++) {
            float t = tmp[a];
            int o = ord[a], b = a - 1;
            while (b >= 0 && tmp[b] > t) {
                tmp[b + 1] = tmp[b];
                ord[b + 1] = ord[b];
                b--;
            }
            tmp[b + 1] = t;
            ord[b + 1] = o;
        }
        return 0.5f * (tmp[3] + tmp[4]);
    }

    /** Returns the number of replaced pixels; modifies {@code f16} in place. shot/read: single-frame noise model (<=0 disables shot scaling). */
    public static int scrub(ByteBuffer f16, int w, int h, double shot, double read) {
        if (w < 16 || h < 16 || f16.capacity() < w * h * 2) return 0;
        short[] s = new short[w * h];
        f16.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer().get(s);

        // robust residual sigma of the darker half of a sparse sample
        float[] tmp = new float[8];
        int[] ord = new int[8];
        int cap = (w / 8 + 1) * (h / 8 + 1);
        float[] ds = new float[cap], ms = new float[cap];
        int n = 0;
        for (int y = 2; y < h - 2; y += 8) {
            for (int x = 2; x < w - 2; x += 8) {
                int i = y * w + x;
                float m = med8(s, i, w, tmp, ord);
                ds[n] = v(s, i) - m;
                ms[n] = m;
                n++;
            }
        }
        if (n < 64) return 0;
        float[] sortedM = Arrays.copyOf(ms, n);
        Arrays.sort(sortedM);
        float mMed = sortedM[n / 2];
        float[] dark = new float[n];
        int nd = 0;
        for (int i = 0; i < n; i++) if (ms[i] <= mMed) dark[nd++] = Math.abs(ds[i]);
        Arrays.sort(dark, 0, nd);
        final float sigma0 = Math.max(1.4826f * dark[nd / 2], 1e-5f);
        final double refVar = shot > 0 ? Math.max(shot * mMed + read, 1e-12) : 1;
        final double shotF = shot, readF = read;

        final int hh = h, ww = w;
        AtomicInteger count = new AtomicInteger();
        int[][] rowIdx = new int[h][];
        short[][] rowVal = new short[h][];
        IntStream.range(3, h - 3).parallel().forEach(y -> {
            float[] t = new float[8];
            int[] o = new int[8];
            int[] idx = null;
            short[] val = null;
            int c = 0;
            for (int x = 3; x < ww - 3; x++) {
                int i = y * ww + x;
                float p = v(s, i);
                float quick = p - 0.25f * (v(s, i - 2) + v(s, i + 2) + v(s, i - 2 * ww) + v(s, i + 2 * ww));
                if (Math.abs(quick) < 0.5f * Math.max(K * sigma0, ABS_FLOOR)) continue;
                float m = med8(s, i, ww, t, o);
                float d = p - m;
                float sig = sigma0;
                if (shotF > 0) sig = (float) (sigma0 * Math.sqrt(Math.max(shotF * Math.max(m, 0) + readF, 0) / refVar));
                float thr = Math.max(K * sig, ABS_FLOOR);
                if (Math.abs(d) < thr) continue;
                if (d < 0 && m < 4 * sig) continue;
                // extended sources raise the other-colour neighbours too
                int raised = 0;
                float adj = Math.max(ADJ_FRACTION * Math.abs(d), 2.5f * sig);
                for (int k = 0; k < 8; k++) {
                    int q = i + AY[k] * ww + AX[k];
                    float mq = 0;
                    float[] a4 = {v(s, q - 2), v(s, q + 2), v(s, q - 2 * ww), v(s, q + 2 * ww)};
                    Arrays.sort(a4);
                    mq = 0.5f * (a4[1] + a4[2]);
                    float dq = v(s, q) - mq;
                    if (d > 0 ? dq > adj : dq < -adj) raised++;
                }
                if (raised >= 2) continue;
                if (idx == null) {
                    idx = new int[64];
                    val = new short[64];
                }
                if (c == idx.length) {
                    idx = Arrays.copyOf(idx, c * 2);
                    val = Arrays.copyOf(val, c * 2);
                }
                idx[c] = i;
                val[c] = s[o[3]];
                c++;
            }
            if (c > 0) {
                rowIdx[y] = Arrays.copyOf(idx, c);
                rowVal[y] = Arrays.copyOf(val, c);
                count.addAndGet(c);
            }
        });
        ByteBuffer out = f16.duplicate().order(ByteOrder.nativeOrder());
        for (int y = 0; y < hh; y++) {
            if (rowIdx[y] == null) continue;
            for (int k = 0; k < rowIdx[y].length; k++) out.putShort(rowIdx[y][k] * 2, rowVal[y][k]);
        }
        return count.get();
    }
}
