package com.particlesdevs.photoncamera.ui.camera.controls;

import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.Mode;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Overlay (top bar) chips that cannot change the output of a capture sub-mode and are hidden there.
 * Hidden chips keep their saved values; relevant chips are never greyed out.
 */
public final class TopBarChipPolicy {
    private TopBarChipPolicy() {}

    /** Hyperlapse records fixed 30 fps HEVC SDR8 without audio or EIS; only speed, size, AF and bitrate apply. */
    private static final Set<String> HYPERLAPSE_HIDDEN = new HashSet<>(Arrays.asList(
            "fps", "quad", "format", "stabilization", "codec", "bit_depth"));
    /** Slow-mo is a fixed AVC SDR8 high-speed session; codec, depth and EIS cannot change it. */
    private static final Set<String> SLOW_MOTION_HIDDEN = new HashSet<>(Arrays.asList(
            "quad", "format", "stabilization", "codec", "bit_depth"));

    public static Set<String> hidden(Mode mode, boolean hyperlapse, boolean slowMotion) {
        if (mode != Mode.VIDEO) return Collections.emptySet();
        if (hyperlapse) return HYPERLAPSE_HIDDEN;
        if (slowMotion) return SLOW_MOTION_HIDDEN;
        return Collections.emptySet();
    }

    public static List<ControlDescriptor> filter(List<ControlDescriptor> items, Mode mode,
                                                 boolean hyperlapse, boolean slowMotion) {
        Set<String> hide = hidden(mode, hyperlapse, slowMotion);
        if (hide.isEmpty()) return items;
        java.util.ArrayList<ControlDescriptor> out = new java.util.ArrayList<>();
        for (ControlDescriptor d : items) if (!hide.contains(d.id)) out.add(d);
        return out;
    }
}
