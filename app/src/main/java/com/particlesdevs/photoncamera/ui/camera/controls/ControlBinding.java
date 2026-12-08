package com.particlesdevs.photoncamera.ui.camera.controls;

/** Capture-side adapter for one control; the only place that touches capture parameters. */
public interface ControlBinding {
    void apply(float value);

    /** Returns the control to automatic; no-op for controls that are not auto-capable. */
    void setAuto();

    float current();

    /** True while the control is under automatic control. */
    boolean isAuto();

    /** Text shown for controls without a numeric value (chips); null to use the descriptor formatter. */
    default String label() { return null; }

    /** False when the device or mode has no backend for this control; views then omit it. */
    default boolean available() { return true; }

    /** Device-specific {min, max} overriding the descriptor range, or null. */
    default float[] range() { return null; }

    /** Icon shown instead of the value text, or null. */
    default android.graphics.drawable.Drawable icon() { return null; }

    /** Tap action of controls that have no slider (cycle a choice, open a panel). */
    default void activate() {}

    /** Discrete values valid right now for the current mode and lens; null for toggles and actions. */
    default java.util.List<ControlOption> options() { return null; }

    /** Extra accessibility state ("fixed"), or null to derive auto/manual. */
    default String stateDescription() { return null; }

    /** Applies an option previously listed by {@link #options()}; false when it was rejected. */
    default boolean select(String value) { return false; }
}
