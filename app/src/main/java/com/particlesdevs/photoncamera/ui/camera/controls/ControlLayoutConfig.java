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

    private static final List<String> R4 = Arrays.asList("overflow", "ev", "iso", "shutter", "aperture", "focus", "histogram");
    /** Less-used controls behind the R4 overflow cell. */
    private static final List<String> OVERFLOW = Arrays.asList("wb", "flash", "grid");
    private static final List<String> OVERLAY_PORTRAIT = Arrays.asList(
            "night_preset", "speed", "stealth", "timer", "frames", "fps", "quad", "format", "resolution", "aspect", "focus_area", "stabilization", "codec", "bit_depth", "bitrate");
    private static final List<String> OVERLAY_LANDSCAPE = Arrays.asList(
            "night_preset", "speed", "stealth", "timer", "frames", "fps", "quad", "format", "resolution", "aspect",
            "focus_area", "stabilization", "codec", "bit_depth", "bitrate");

    /** Always visible at the overlay end; never scrolls. */
    private static final List<String> PINNED = Arrays.asList("color_profile", "settings");

    private ControlLayoutConfig() {}

    public static List<String> overflow() { return OVERFLOW; }

    public static List<String> slot(ControlDescriptor.Slot slot, Orientation o) {
        switch (slot) {
            case R4: return R4;
            case OVERLAY: return o == Orientation.LANDSCAPE ? OVERLAY_LANDSCAPE : OVERLAY_PORTRAIT;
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
