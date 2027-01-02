package com.particlesdevs.photoncamera.ui.camera.controls;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Declarative layout: ordered control ids per slot and orientation. Moving or reordering a control
 * is an edit here, not a layout rewrite.
 */
public final class ControlLayoutConfig {
    public enum Orientation { PORTRAIT, LANDSCAPE }

    private static final List<String> R4 = Arrays.asList("overflow", "ev", "iso", "shutter", "aperture", "focus", "meter", "histogram");
    /** Less-used controls behind the R4 overflow cell. */
    private static final List<String> OVERFLOW = Arrays.asList("wb", "grid");
    /**
     * Chips shared by the modes come first so they keep their place; FORMAT and CODEC share a slot
     * (stills and video). Mode-specific chips follow.
     */
    private static final List<String> OVERLAY = Arrays.asList(
            "resolution", "format", "codec", "aspect", "focus_area", "stabilization", "flash", "range", "timer",
            "frames", "bracket", "fps", "quad", "bit_depth", "bitrate", "night_preset", "speed", "stealth");

    /** Always visible at the overlay end; never scrolls. */
    private static final List<String> PINNED = Arrays.asList("color_profile", "settings");

    private ControlLayoutConfig() {}

    public static List<String> overflow() { return OVERFLOW; }

    public static List<String> slot(ControlDescriptor.Slot slot, Orientation o) {
        switch (slot) {
            case R4: return R4;
            case OVERLAY: return OVERLAY;
            case PINNED: return PINNED;
            default: return Collections.emptyList();
        }
    }

    /** Controls to render for a slot, mode and orientation, in configured order. */
    public static List<ControlDescriptor> resolve(ControlDescriptor.Slot slot, ControlDescriptor.Mode mode,
                                                  Orientation o) {
        ArrayList<ControlDescriptor> out = new ArrayList<>();
        for (String id : slot(slot, o)) {
            ControlDescriptor d = CameraControlRegistry.get(id);
            if (d != null && d.visibleIn(mode)) out.add(d);
        }
        return out;
    }
}
