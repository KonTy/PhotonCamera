package com.particlesdevs.photoncamera.ui.camera.controls;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/** Declarative description of one camera control; views render from it, bindings apply it. */
public final class ControlDescriptor {
    public enum Slot { R4, OVERLAY, PINNED, HIDDEN }

    public enum Mode { PHOTO, VIDEO, NIGHT }

    /** The single capture binding of a control; resolved to a {@link ControlBinding} at runtime. */
    public enum BindingKey {
        EV, ISO, SHUTTER, WB, FOCUS, HISTOGRAM, FORMAT, RESOLUTION, ASPECT, FOCUS_AREA,
        STABILIZATION, COLOR_PROFILE, TIMER, GRID, FLASH, SETTINGS, FPS, QUAD, NIGHT_PRESET, CODEC, BITRATE, BIT_DEPTH, APERTURE, SPEED, SCREEN_OFF, FRAMES, RANGE, BRACKET, METER, OVERFLOW
    }

    /** Formats a raw control value for display. */
    public interface Formatter { String format(float value); }

    public final String id, label;
    public final int iconRes;
    public final Formatter formatter;
    public final float min, max, step;
    public final boolean autoCapable;
    public final BindingKey binding;
    public final Set<Mode> modes;
    public final Slot defaultSlot;

    public ControlDescriptor(String id, String label, int iconRes, Formatter formatter, float min, float max,
                             float step, boolean autoCapable, BindingKey binding,
                             Set<Mode> modes, Slot defaultSlot) {
        this.id = id;
        this.label = label;
        this.iconRes = iconRes;
        this.formatter = formatter;
        this.min = min;
        this.max = max;
        this.step = step;
        this.autoCapable = autoCapable;
        this.binding = binding;
        this.modes = EnumSet.copyOf(modes);
        this.defaultSlot = defaultSlot;
    }

    public boolean visibleIn(Mode mode) { return modes.contains(mode); }

    /** True for controls with a numeric range that a slider can drive. */
    public boolean adjustable() { return max > min; }

    public static Formatter plain(String fmt) { return v -> String.format(Locale.US, fmt, v); }
}
