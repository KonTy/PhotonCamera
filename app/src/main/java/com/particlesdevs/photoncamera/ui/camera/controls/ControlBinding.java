package com.particlesdevs.photoncamera.ui.camera.controls;

/** Capture-side adapter for one control; the only place that touches capture parameters. */
public interface ControlBinding {
    void apply(float value);

    /** Returns the control to automatic; no-op for controls that are not auto-capable. */
    void setAuto();

    float current();

    /** True while the control is under automatic control. */
    boolean isAuto();
}
