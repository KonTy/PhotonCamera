package com.particlesdevs.photoncamera.ui.camera;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

/** Session-only fixed-infinity focus for the debug Night-sky start; remembers the prior value and restores it on stop. */
final class DebugFocusOverride {
    static final double INFINITY_DIOPTERS = 0.0d;

    private DoubleConsumer setter;
    private double prior;

    /** Keeps the first prior value if called again before a restore. */
    synchronized void begin(DoubleSupplier getter, DoubleConsumer setter) {
        if (this.setter == null) {
            this.setter = setter;
            prior = getter.getAsDouble();
        }
        setter.accept(INFINITY_DIOPTERS);
    }

    /** Mode switches reset manual focus to auto, so the override is re-applied right before the shutter click. */
    synchronized boolean reapply() {
        if (setter == null) return false;
        setter.accept(INFINITY_DIOPTERS);
        return true;
    }

    synchronized boolean restore() {
        if (setter == null) return false;
        setter.accept(prior);
        setter = null;
        return true;
    }
}
