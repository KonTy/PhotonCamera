package com.particlesdevs.photoncamera.ui.camera.pull;

import android.content.Context;
import android.content.SharedPreferences;

/** Per-target ramp settings persisted in one small preference file. */
public final class PullSettings {
    private PullSettings() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("pull_ramp", Context.MODE_PRIVATE); }

    public static void load(Context c, String target, RampController.Settings s) {
        SharedPreferences p = prefs(c);
        s.fullSpanSeconds = p.getFloat(target + ".seconds", s.fullSpanSeconds);
        s.rate = p.getFloat(target + ".rate", s.rate);
        s.deadZone = p.getFloat(target + ".dead", s.deadZone);
        s.curve = new EasingCurve(p.getFloat(target + ".in", 1f), p.getFloat(target + ".out", 1f));
    }

    public static void save(Context c, String target, RampController.Settings s) {
        prefs(c).edit().putFloat(target + ".seconds", s.fullSpanSeconds).putFloat(target + ".rate", s.rate).putFloat(target + ".dead", s.deadZone)
                .putFloat(target + ".in", s.curve.easeIn).putFloat(target + ".out", s.curve.easeOut).apply();
    }
}
