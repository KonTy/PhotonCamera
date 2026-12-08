package com.particlesdevs.photoncamera.ui.camera;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

import com.particlesdevs.photoncamera.settings.PreferenceKeys;

/**
 * The one source of bar backgrounds (top bar, lens bar, shutter/mode bar, R4 row, popups).
 * Blur: a dark tint over the GL-blurred preview (plain tint where blur is unavailable).
 * Black: opaque #000.
 */
public final class BarStyle {
    public enum Mode { BLUR, BLACK }

    public static final String VALUE_BLUR = "blur", VALUE_BLACK = "black", DEFAULT_VALUE = VALUE_BLUR;
    /** 70% black: white text stays above 4.5:1 even over a white sky. */
    static final int BLUR_TINT = 0xB3000000;
    /** Popup windows cannot sample the GL blur, so they take a nearly opaque tint. */
    static final int BLUR_POPUP = 0xF0121417;

    private BarStyle() {}

    public static Mode parse(String value) {
        return VALUE_BLACK.equals(value) ? Mode.BLACK : Mode.BLUR;
    }

    public static int background(Mode m) { return m == Mode.BLACK ? Color.BLACK : BLUR_TINT; }

    public static int popup(Mode m) { return m == Mode.BLACK ? Color.BLACK : BLUR_POPUP; }

    public static boolean blurs(Mode m) { return m == Mode.BLUR; }

    public static Mode current() { return parse(PreferenceKeys.getBarBackground()); }

    public static int popupColor() { return popup(current()); }

    public static void apply(View bar) { if (bar != null) bar.setBackgroundColor(background(current())); }

    /** Rounded variant for pill bars. */
    public static void applyPill(View bar, float radiusPx) {
        if (bar == null) return;
        GradientDrawable d = new GradientDrawable();
        d.setColor(background(current()));
        d.setCornerRadius(radiusPx);
        bar.setBackground(d);
    }
}
