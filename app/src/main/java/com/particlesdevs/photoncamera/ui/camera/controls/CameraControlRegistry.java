package com.particlesdevs.photoncamera.ui.camera.controls;

import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.BindingKey;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.Mode;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.Slot;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** All known camera controls. Add a control by adding one descriptor and one binding. */
public final class CameraControlRegistry {
    private static final EnumSet<Mode> ALL = EnumSet.allOf(Mode.class);
    private static final Map<String, ControlDescriptor> BY_ID = new LinkedHashMap<>();

    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("ev", "EV"), Map.entry("iso", "ISO"), Map.entry("shutter", "SHUTTER"),
            Map.entry("wb", "WB"), Map.entry("focus", "FOCUS"), Map.entry("histogram", "HIST"),
            Map.entry("format", "FORMAT"), Map.entry("resolution", "RES"), Map.entry("aspect", "ASPECT"),
            Map.entry("focus_area", "AF AREA"), Map.entry("stabilization", "STEADY"), Map.entry("frames", "FRAMES"),
            Map.entry("range", "RANGE"), Map.entry("bracket", "BRACKET"), Map.entry("color_profile", "COLOR"), Map.entry("timer", "TIMER"), Map.entry("grid", "GRID"),
            Map.entry("flash", "FLASH"), Map.entry("settings", "SETTINGS"), Map.entry("fps", "FPS"),
            Map.entry("quad", "QUAD"), Map.entry("night_preset", "NIGHT"),
            Map.entry("codec", "CODEC"), Map.entry("bitrate", "BITRATE"),
            Map.entry("bit_depth", "BIT DEPTH"), Map.entry("speed", "SPEED"), Map.entry("stealth", "SOR"), Map.entry("aperture", "APERTURE"), Map.entry("overflow", "MORE"), Map.entry("meter", "METER"));

    private static final Map<String, Integer> ICONS = Map.of(
            "ev", com.particlesdevs.photoncamera.R.drawable.ic_r4_ev,
            "iso", com.particlesdevs.photoncamera.R.drawable.ic_r4_iso,
            "shutter", com.particlesdevs.photoncamera.R.drawable.ic_r4_shutter,
            "wb", com.particlesdevs.photoncamera.R.drawable.ic_r4_wb,
            "focus", com.particlesdevs.photoncamera.R.drawable.ic_r4_focus,
            "aperture", com.particlesdevs.photoncamera.R.drawable.ic_r4_aperture,
            "color_profile", com.particlesdevs.photoncamera.R.drawable.ic_color_profile,
            "settings", com.particlesdevs.photoncamera.R.drawable.ic_settings);

    static {
        add("ev", ControlDescriptor.plain("%+.1f"), -4f, 4f, 1f / 3f, true, BindingKey.EV, ALL, Slot.R4);
        add("iso", ControlDescriptor.plain("%.0f"), 50f, 6400f, 1f, true, BindingKey.ISO, EnumSet.of(Mode.PHOTO, Mode.VIDEO), Slot.R4);
        add("shutter", CameraControlRegistry::formatShutter, 1e-5f, 30f, 0f, true,
                BindingKey.SHUTTER, EnumSet.of(Mode.PHOTO, Mode.VIDEO), Slot.R4);
        add("overflow", v -> "\u22EF", 0f, 0f, 0f, true, BindingKey.OVERFLOW, ALL, Slot.R4);
        add("wb", ControlDescriptor.plain("%.0fK"), 2000f, 10000f, 100f, true, BindingKey.WB, ALL, Slot.R4);
        add("aperture", ControlDescriptor.plain("%.1f"), 0f, 0f, 0f, false, BindingKey.APERTURE, EnumSet.of(Mode.PHOTO, Mode.VIDEO), Slot.R4);
        add("focus", ControlDescriptor.plain("%.2f"), 0f, 1f, 0f, true, BindingKey.FOCUS, ALL, Slot.R4);
        add("meter", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.METER, ALL, Slot.R4);
        add("histogram", v -> v > 0 ? "on" : "off", 0f, 0f, 0f, false, BindingKey.HISTOGRAM, ALL, Slot.R4);
        add("format", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.FORMAT, ALL, Slot.OVERLAY);
        add("resolution", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.RESOLUTION, ALL, Slot.OVERLAY);
        add("aspect", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.ASPECT, ALL, Slot.OVERLAY);
        add("focus_area", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.FOCUS_AREA, ALL, Slot.OVERLAY);
        add("stabilization", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.STABILIZATION,
                EnumSet.of(Mode.PHOTO, Mode.VIDEO, Mode.NIGHT), Slot.OVERLAY);
        add("frames", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.FRAMES,
                EnumSet.of(Mode.PHOTO, Mode.NIGHT), Slot.OVERLAY);
        add("color_profile", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.COLOR_PROFILE, ALL, Slot.PINNED);
        add("timer", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.TIMER,
                EnumSet.of(Mode.PHOTO, Mode.NIGHT), Slot.OVERLAY);
        add("grid", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.GRID, ALL, Slot.OVERLAY);
        add("flash", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.FLASH, ALL, Slot.OVERLAY);
        add("settings", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.SETTINGS, ALL, Slot.PINNED);
        add("range", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.RANGE,
                EnumSet.of(Mode.PHOTO, Mode.VIDEO), Slot.OVERLAY);
        add("bracket", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.BRACKET,
                ALL, Slot.OVERLAY);
        add("fps", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.FPS, ALL, Slot.OVERLAY);
        add("quad", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.QUAD, ALL, Slot.OVERLAY);
        add("night_preset", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.NIGHT_PRESET,
                EnumSet.of(Mode.NIGHT), Slot.OVERLAY);
        add("codec", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.CODEC,
                EnumSet.of(Mode.VIDEO), Slot.OVERLAY);
        add("bit_depth", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.BIT_DEPTH,
                EnumSet.of(Mode.VIDEO), Slot.OVERLAY);
        add("bitrate", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.BITRATE,
                EnumSet.of(Mode.VIDEO), Slot.OVERLAY);
        add("speed", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.SPEED,
                EnumSet.of(Mode.VIDEO), Slot.OVERLAY);
        add("stealth", ControlDescriptor.plain("%.0f"), 0f, 0f, 0f, false, BindingKey.SCREEN_OFF,
                EnumSet.of(Mode.VIDEO), Slot.OVERLAY);
    }

    /** Controls that open the options popup. */
    private static final java.util.Set<String> PICKERS = java.util.Set.of(
            "format", "resolution", "aspect", "focus_area", "stabilization", "frames", "range", "bracket", "color_profile", "timer", "grid", "flash", "fps", "night_preset", "codec", "bitrate", "bit_depth", "aperture", "speed", "stealth", "meter");
    /** Chips with a single on/off meaning that stay one-tap toggles. */
    private static final java.util.Set<String> TOGGLES = java.util.Set.of("quad");

    public static boolean isPicker(String id) { return PICKERS.contains(id); }

    public static boolean isToggle(String id) { return TOGGLES.contains(id); }

    private CameraControlRegistry() {}

    static String formatShutter(float seconds) {
        if (seconds >= 1f) return String.format(Locale.US, "%.1fs", seconds);
        return "1/" + Math.round(1f / Math.max(seconds, 1e-6f));
    }

    private static void add(String id, ControlDescriptor.Formatter f, float min, float max, float step,
                            boolean auto, BindingKey key, EnumSet<Mode> modes, Slot slot) {
        BY_ID.put(id, new ControlDescriptor(id, LABELS.getOrDefault(id, id), ICONS.getOrDefault(id, 0), f, min, max, step, auto, key, modes, slot));
    }

    public static ControlDescriptor get(String id) { return BY_ID.get(id); }

    public static Map<String, ControlDescriptor> all() { return Collections.unmodifiableMap(BY_ID); }
}
