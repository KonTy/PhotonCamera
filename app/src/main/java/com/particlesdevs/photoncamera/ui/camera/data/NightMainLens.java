package com.particlesdevs.photoncamera.ui.camera.data;

import android.hardware.camera2.CameraCharacteristics;

import java.util.Map;

/** Picks the 1x main back lens (largest sensor, OIS) that Night mode starts on. */
public final class NightMainLens {
    private static final float MAIN_35MM_MM = 26f;

    private NightMainLens() {
    }

    /** Returns the back lens id to use, or {@code current} when it is front-facing or no better lens exists. */
    public static String forNight(Map<String, CameraLensData> lenses, String current) {
        if (lenses == null) return current;
        CameraLensData cur = lenses.get(current);
        if (cur == null || cur.getFacing() != CameraCharacteristics.LENS_FACING_BACK) return current;
        String best = current;
        double bestDist = Double.MAX_VALUE;
        for (Map.Entry<String, CameraLensData> e : lenses.entrySet()) {
            CameraLensData d = e.getValue();
            if (d.getFacing() != CameraCharacteristics.LENS_FACING_BACK || d.getCamera35mmFocalLength() <= 0f) continue;
            double dist = Math.abs(Math.log(d.getCamera35mmFocalLength() / MAIN_35MM_MM));
            if (dist < bestDist) {
                bestDist = dist;
                best = e.getKey();
            }
        }
        return best;
    }
}
