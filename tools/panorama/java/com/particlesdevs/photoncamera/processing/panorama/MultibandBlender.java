package com.particlesdevs.photoncamera.processing.panorama;

/** JNI-free Burt-Adelson Laplacian-pyramid blend of two single-channel float images. mask=1 selects image a. */
public final class MultibandBlender {
    private MultibandBlender() {}

    public static float[] blend(float[] a, float[] b, float[] mask, int w, int h, int levels) {
        int n = w * h;
        if (a.length != n || b.length != n || mask.length != n) throw new IllegalArgumentException("size");
        int maxLevels = 1;
        for (int s = Math.min(w, h); s >= 8; s /= 2) maxLevels++;
        levels = Math.max(1, Math.min(levels, maxLevels));
        float[][] ga = gaussian(a, w, h, levels), gb = gaussian(b, w, h, levels), gm = gaussian(mask, w, h, levels);
        int[] ws = new int[levels], hs = new int[levels];
        ws[0] = w; hs[0] = h;
        for (int i = 1; i < levels; i++) { ws[i] = (ws[i - 1] + 1) / 2; hs[i] = (hs[i - 1] + 1) / 2; }
        float[] cur = null;
        for (int i = levels - 1; i >= 0; i--) {
            float[] out = new float[ws[i] * hs[i]];
            float[] ua = null, ub = null;
            if (i < levels - 1) {
                ua = up(ga[i + 1], ws[i + 1], hs[i + 1], ws[i], hs[i]);
                ub = up(gb[i + 1], ws[i + 1], hs[i + 1], ws[i], hs[i]);
            }
            for (int k = 0; k < out.length; k++) {
                float la = ua == null ? ga[i][k] : ga[i][k] - ua[k];
                float lb = ub == null ? gb[i][k] : gb[i][k] - ub[k];
                out[k] = gm[i][k] * la + (1 - gm[i][k]) * lb;
            }
            if (cur != null) {
                float[] uc = up(cur, ws[i + 1], hs[i + 1], ws[i], hs[i]);
                for (int k = 0; k < out.length; k++) out[k] += uc[k];
            }
            cur = out;
        }
        return cur;
    }

    private static float[][] gaussian(float[] src, int w, int h, int levels) {
        float[][] g = new float[levels][];
        g[0] = src;
        int cw = w, ch = h;
        for (int i = 1; i < levels; i++) {
            g[i] = down(g[i - 1], cw, ch);
            cw = (cw + 1) / 2; ch = (ch + 1) / 2;
        }
        return g;
    }

    private static final float[] K = {1 / 16f, 4 / 16f, 6 / 16f, 4 / 16f, 1 / 16f};

    private static float[] down(float[] s, int w, int h) {
        float[] t = new float[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float v = 0;
            for (int k = -2; k <= 2; k++) v += K[k + 2] * s[y * w + clamp(x + k, w)];
            t[y * w + x] = v;
        }
        int ow = (w + 1) / 2, oh = (h + 1) / 2;
        float[] o = new float[ow * oh];
        for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++) {
            float v = 0;
            for (int k = -2; k <= 2; k++) v += K[k + 2] * t[clamp(2 * y + k, h) * w + 2 * x];
            o[y * ow + x] = v;
        }
        return o;
    }

    private static float[] up(float[] s, int sw, int sh, int w, int h) {
        float[] o = new float[w * h];
        for (int y = 0; y < h; y++) {
            float fy = (y - 0.5f) / 2f + 0.25f; // pixel-centre mapping
            int y0 = (int) Math.floor(fy); float ty = fy - y0;
            for (int x = 0; x < w; x++) {
                float fx = (x - 0.5f) / 2f + 0.25f;
                int x0 = (int) Math.floor(fx); float tx = fx - x0;
                float v00 = s[clamp(y0, sh) * sw + clamp(x0, sw)], v01 = s[clamp(y0, sh) * sw + clamp(x0 + 1, sw)];
                float v10 = s[clamp(y0 + 1, sh) * sw + clamp(x0, sw)], v11 = s[clamp(y0 + 1, sh) * sw + clamp(x0 + 1, sw)];
                o[y * w + x] = (1 - ty) * ((1 - tx) * v00 + tx * v01) + ty * ((1 - tx) * v10 + tx * v11);
            }
        }
        return o;
    }

    private static int clamp(int v, int n) { return v < 0 ? 0 : (v >= n ? n - 1 : v); }
}
