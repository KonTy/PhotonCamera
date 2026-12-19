package com.particlesdevs.photoncamera.processing.parameters;

import android.graphics.Bitmap;

/**
 * Shadow chroma denoise for stacked Night output. After the large white-balance
 * and brightness gains, dark regions keep coarse purple/magenta chroma noise
 * that luma-only stacking cannot remove. Chroma (Cb/Cr) of dark pixels is
 * replaced by a darkness-weighted, bilinearly interpolated block average;
 * luma is untouched, so detail stays.
 */
public final class NightChromaDenoise {
    public static final int BLOCK = 32;
    private static final int BAND = 256;

    private final int width, height, bw, bh;
    private final float[] cb, cr, wt;

    public NightChromaDenoise(int width, int height) {
        this.width = width;
        this.height = height;
        bw = (width + BLOCK - 1) / BLOCK;
        bh = (height + BLOCK - 1) / BLOCK;
        cb = new float[bw * bh];
        cr = new float[bw * bh];
        wt = new float[bw * bh];
    }

    /** Weight of a pixel: 1 in deep shadow, 0 above mid-grey. */
    static float shadowWeight(float y) {
        float w = (0.75f - y) / 0.4f;
        return w < 0f ? 0f : Math.min(w, 1f);
    }

    private static float luma(int p) {
        return (0.299f * ((p >> 16) & 255) + 0.587f * ((p >> 8) & 255) + 0.114f * (p & 255)) / 255f;
    }

    public void accumulate(int[] px, int y0, int rows) {
        for (int r = 0; r < rows; r++) {
            int by = (y0 + r) / BLOCK;
            for (int x = 0; x < width; x++) {
                int p = px[r * width + x];
                float y = luma(p);
                float w = shadowWeight(y);
                if (w <= 0f) continue;
                int i = by * bw + x / BLOCK;
                cb[i] += w * (((p & 255) / 255f) - y);
                cr[i] += w * ((((p >> 16) & 255) / 255f) - y);
                wt[i] += w;
            }
        }
    }

    public void finish() {
        for (int i = 0; i < wt.length; i++) {
            if (wt[i] > 0f) {
                cb[i] /= wt[i];
                cr[i] /= wt[i];
            }
        }
    }

    public void apply(int[] px, int y0, int rows) {
        for (int r = 0; r < rows; r++) {
            float fy = Math.max(0f, Math.min(bh - 1f, (y0 + r + 0.5f) / BLOCK - 0.5f));
            int iy = Math.min((int) fy, Math.max(bh - 2, 0));
            float ty = fy - iy;
            int iy1 = Math.min(iy + 1, bh - 1);
            for (int x = 0; x < width; x++) {
                int p = px[r * width + x];
                float y = luma(p);
                float w = shadowWeight(y);
                if (w <= 0f) continue;
                float fx = Math.max(0f, Math.min(bw - 1f, (x + 0.5f) / BLOCK - 0.5f));
                int ix = Math.min((int) fx, Math.max(bw - 2, 0));
                float tx = fx - ix;
                int ix1 = Math.min(ix + 1, bw - 1);
                float sb = 0f, sr = 0f, sw = 0f;
                for (int k = 0; k < 4; k++) {
                    int i = (k < 2 ? iy : iy1) * bw + ((k & 1) == 0 ? ix : ix1);
                    float f = (k < 2 ? 1 - ty : ty) * ((k & 1) == 0 ? 1 - tx : tx);
                    if (wt[i] <= 0f) continue;
                    sb += f * cb[i];
                    sr += f * cr[i];
                    sw += f;
                }
                if (sw <= 0f) continue;
                sb /= sw;
                sr /= sw;
                float ob = (p & 255) / 255f - y, or = ((p >> 16) & 255) / 255f - y;
                float nb = ob + w * (sb - ob), nr = or + w * (sr - or);
                float ng = (y - 0.299f * (y + nr) - 0.114f * (y + nb)) / 0.587f - y;
                px[r * width + x] = 0xFF000000 | (c(y + nr) << 16) | (c(y + ng) << 8) | c(y + nb);
            }
        }
    }

    private static int c(float v) {
        return v <= 0f ? 0 : v >= 1f ? 255 : (int) (v * 255f + 0.5f);
    }

    /** In-place on a mutable bitmap; band-wise to keep memory flat. Returns the bitmap used. */
    public static Bitmap apply(Bitmap bmp) {
        Bitmap out = bmp.isMutable() ? bmp : bmp.copy(Bitmap.Config.ARGB_8888, true);
        int w = out.getWidth(), h = out.getHeight();
        NightChromaDenoise d = new NightChromaDenoise(w, h);
        int[] band = new int[w * BAND];
        for (int y = 0; y < h; y += BAND) {
            int rows = Math.min(BAND, h - y);
            out.getPixels(band, 0, w, 0, y, w, rows);
            d.accumulate(band, y, rows);
        }
        d.finish();
        for (int y = 0; y < h; y += BAND) {
            int rows = Math.min(BAND, h - y);
            out.getPixels(band, 0, w, 0, y, w, rows);
            d.apply(band, y, rows);
            out.setPixels(band, 0, w, 0, y, w, rows);
        }
        return out;
    }
}
