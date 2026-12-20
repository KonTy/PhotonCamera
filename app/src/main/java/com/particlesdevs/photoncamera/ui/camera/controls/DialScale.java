package com.particlesdevs.photoncamera.ui.camera.controls;

import java.util.ArrayList;
import java.util.List;

/** Valid stops of a dial: third-stop steps for wide ranges, fixed steps otherwise. Pure, no Android. */
public final class DialScale {
    public static final int MAJOR_EVERY = 3;
    private static final int DEFAULT_LINEAR_STOPS = 60;
    private final float[] values;

    private DialScale(float[] values) { this.values = values; }

    static DialScale videoShutter(float min, float max, int fps) {
        List<Long> stops = com.particlesdevs.photoncamera.circularbarlib.control.ShutterStops
                .fpsMultiples(Math.round(min * 1e9), Math.round(max * 1e9), fps);
        float[] seconds = new float[stops.size()];
        for (int i = 0; i < seconds.length; i++) seconds[i] = stops.get(i) / 1e9f;
        return new DialScale(seconds);
    }

    public static DialScale of(float min, float max, float step) {
        List<Float> out = new ArrayList<>();
        if (max <= min) {
            out.add(min);
        } else if (min > 0 && max / min >= 20f) {
            double factor = Math.pow(2, 1.0 / 3);
            for (double v = min; v < max * 0.999; v *= factor) out.add((float) v);
            out.add(max);
        } else {
            float s = step > 0 ? step : (max - min) / DEFAULT_LINEAR_STOPS;
            int n = Math.round((max - min) / s);
            for (int i = 0; i <= n; i++) out.add(min + i * s);
            if (out.get(out.size() - 1) < max - s * 0.01f) out.add(max);
        }
        float[] a = new float[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return new DialScale(a);
    }

    public int size() { return values.length; }

    public float value(int index) { return values[clamp(index)]; }

    public int clamp(int index) { return Math.max(0, Math.min(values.length - 1, index)); }

    /** Index of the stop closest to {@code v}. */
    public int nearest(float v) {
        int best = 0;
        float bestDistance = Float.MAX_VALUE;
        for (int i = 0; i < values.length; i++) {
            float d = Math.abs(values[i] - v);
            if (d < bestDistance) { bestDistance = d; best = i; }
        }
        return best;
    }

    public boolean isMajor(int index) { return index % MAJOR_EVERY == 0; }

    /** Decides whether a notch change may buzz: enabled, and not faster than one tick per interval. */
    public static boolean shouldTick(boolean enabled, long nowMs, long lastTickMs, long minIntervalMs) {
        return enabled && nowMs - lastTickMs >= minIntervalMs;
    }
}
