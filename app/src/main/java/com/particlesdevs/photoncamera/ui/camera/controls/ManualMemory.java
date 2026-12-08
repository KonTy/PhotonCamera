package com.particlesdevs.photoncamera.ui.camera.controls;

import java.util.EnumMap;
import java.util.Map;

/** Remembers manual control values (ev, iso, exposure, wb, focus) per mode; unseen modes are Auto. */
public final class ManualMemory {
    private final Map<ControlDescriptor.Mode, double[]> saved = new EnumMap<>(ControlDescriptor.Mode.class);

    /** Stores values for a mode; all-auto values clear the entry. */
    public void save(ControlDescriptor.Mode mode, double ev, double iso, double exposure, double wb,
                     double focus, boolean manual) {
        if (manual) saved.put(mode, new double[]{ev, iso, exposure, wb, focus});
        else saved.remove(mode);
    }

    /** Values {ev, iso, exposure, wb, focus} last saved for the mode, or null for Auto. */
    public double[] recall(ControlDescriptor.Mode mode) {
        double[] v = saved.get(mode);
        return v == null ? null : v.clone();
    }
}
