package com.particlesdevs.photoncamera.processing.parameters;

import android.graphics.Bitmap;

/** Night 3 MP: 2x2 box downsample in linear light, which halves the noise std of the output. */
public final class NightDownscale {
    public static final String PREF_KEY = "pref_night_3mp";

    private static final float[] TO_LIN = new float[256];

    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            TO_LIN[i] = (float) (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
        }
    }

    private NightDownscale() {}

    public static boolean enabled() {
        try {
            android.content.Context c =
                    com.particlesdevs.photoncamera.app.PhotonCamera.getSettingsManagerStatic().getContext();
            return androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
                    .getBoolean(PREF_KEY, false);
        } catch (Throwable t) {
            return false;
        }
    }

    private static int encode(float lin) {
        double v = lin <= 0.0031308 ? lin * 12.92 : 1.055 * Math.pow(lin, 1 / 2.4) - 0.055;
        return Math.min(255, Math.max(0, (int) Math.round(v * 255.0)));
    }

    /** Returns a (w/2)x(h/2) ARGB array. */
    public static int[] box2x(int[] px, int w, int h) {
        int ow = w / 2, oh = h / 2;
        int[] out = new int[ow * oh];
        for (int y = 0; y < oh; y++) {
            for (int x = 0; x < ow; x++) {
                float r = 0, g = 0, b = 0;
                for (int k = 0; k < 4; k++) {
                    int p = px[(2 * y + (k >> 1)) * w + 2 * x + (k & 1)];
                    r += TO_LIN[(p >> 16) & 255];
                    g += TO_LIN[(p >> 8) & 255];
                    b += TO_LIN[p & 255];
                }
                out[y * ow + x] = 0xFF000000 | (encode(r * 0.25f) << 16) | (encode(g * 0.25f) << 8) | encode(b * 0.25f);
            }
        }
        return out;
    }

    public static Bitmap apply(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        int[] out = box2x(px, w, h);
        Bitmap dst = Bitmap.createBitmap(w / 2, h / 2, Bitmap.Config.ARGB_8888);
        dst.setPixels(out, 0, w / 2, 0, 0, w / 2, h / 2);
        return dst;
    }
}
