package com.particlesdevs.photoncamera.ui.camera.controls;

/** One selectable value of a chip control, as listed by the overlay options popup. */
public final class ControlOption {
    public final String value, label;
    public final boolean enabled, current;

    public ControlOption(String value, String label, boolean enabled, boolean current) {
        this.value = value;
        this.label = label;
        this.enabled = enabled;
        this.current = current;
    }
}
