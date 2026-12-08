package com.particlesdevs.photoncamera.processing.parameters;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Removes vertical readout banding from the merged Night Bayer (normalized fp16) before lift. For every column and
 * CFA row parity the robust median of that column's dark pixels is compared with the median of the neighbouring
 * same-colour columns; the difference is a per-column offset that is subtracted from the whole column. Scene
 * structure is left alone because only dark pixels vote, the neighbourhood absorbs slow variation, and offsets
 * are clamped to a small multiple of the dark noise.
 */
public final class NightColumnBand {
    static final int RADIUS = 8;              // same-colour columns on each side
    static final float DARK_FRACTION = 0.4f;  // pixels at or below this percentile of their CFA class are "dark"
    static final float CLAMP_SIGMA = 1.5f;
    private static final float[] LUT = new float[65536];
    static {
        for (int i = 0; i < 65536; i++) LUT[i] = NightNoiseProbe.half((short) i);
    }

    private NightColumnBand() {}

    static short toHalf(float f) {
        int bits = Float.floatToIntBits(f), s = (bits >>> 16) & 0x8000, a = bits & 0x7fffffff;
        if (a == 0) return (short) s;
        int e = ((a >> 23) & 0xff) - 127 + 15, m = a & 0x7fffff;
        if (e >= 31) return (short) (s | 0x7bff);
        if (e <= 0) {
            if (e < -10) return (short) s;
            m |= 0x800000;
            return (short) (s | ((m + (1 << (13 - e))) >> (14 - e)));
        }
        int r = (e << 10) + ((m + 0x1000) >> 13);
        return (short) (s | Math.min(r, 0x7bff));
    }

    /** Returns the RMS of the applied offsets (normalized units); {@code sigmaOut[0]} receives the dark sigma. */
    public static double fix(ByteBuffer f16, int w, int h, double[] sigmaOut) {
        if (w < 4 * RADIUS || h < 64 || f16.capacity() < w * h * 2) return 0;
        short[] s = new short[w * h];
        f16.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer().get(s);
        double sq = 0;
        long cnt = 0;
        double sigSum = 0;
        for (int py = 0; py < 2; py++) {
            for (int px = 0; px < 2; px++) {
                // per-class dark threshold from a sparse sample
                int cap = (w / 2 / 4 + 1) * (h / 2 / 4 + 1);
                float[] smp = new float[cap];
                int n = 0;
                for (int y = py; y < h; y += 8) for (int x = px; x < w; x += 8) smp[n++] = LUT[s[y * w + x] & 0xffff];
                Arrays.sort(smp, 0, n);
                float thr = smp[(int) (DARK_FRACTION * (n - 1))];
                int cols = (w - px + 1) / 2, rows = (h - py + 1) / 2;
                float[] med = new float[cols], sg = new float[cols];
                boolean[] ok = new boolean[cols];
                float[] col = new float[rows];
                for (int c = 0; c < cols; c++) {
                    int x = px + 2 * c, m = 0;
                    for (int y = py; y < h; y += 2) {
                        float v = LUT[s[y * w + x] & 0xffff];
                        if (v <= thr) col[m++] = v;
                    }
                    if (m < Math.max(32, rows / 16)) continue;
                    Arrays.sort(col, 0, m);
                    med[c] = col[m / 2];
                    sg[c] = col[(int) (0.84 * (m - 1))] - col[(int) (0.16 * (m - 1))];
                    ok[c] = true;
                }
                float[] sgs = new float[cols];
                int ns = 0;
                for (int c = 0; c < cols; c++) if (ok[c]) sgs[ns++] = sg[c] * 0.5f;
                if (ns < 2 * RADIUS) continue;
                Arrays.sort(sgs, 0, ns);
                float sigma = sgs[ns / 2];
                sigSum += sigma;
                float clamp = CLAMP_SIGMA * sigma;
                float[] off = new float[cols];
                for (int c = 0; c < cols; c++) {
                    if (!ok[c]) continue;
                    float[] nb = new float[2 * RADIUS];
                    int k = 0;
                    for (int d = -RADIUS; d <= RADIUS; d++) {
                        int q = c + d;
                        if (d != 0 && q >= 0 && q < cols && ok[q]) nb[k++] = med[q];
                    }
                    if (k < RADIUS) continue;
                    Arrays.sort(nb, 0, k);
                    float o = med[c] - nb[k / 2];
                    off[c] = Math.max(-clamp, Math.min(clamp, o));
                }
                for (int c = 0; c < cols; c++) {
                    float o = off[c];
                    if (o == 0) continue;
                    int x = px + 2 * c;
                    for (int y = py; y < h; y += 2) {
                        int i = y * w + x;
                        s[i] = toHalf(LUT[s[i] & 0xffff] - o);
                    }
                    sq += (double) o * o;
                    cnt++;
                }
            }
        }
        if (sigmaOut != null && sigmaOut.length > 0) sigmaOut[0] = sigSum / 4;
        if (cnt == 0) return 0;
        f16.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer().put(s);
        return Math.sqrt(sq / cnt);
    }
}
