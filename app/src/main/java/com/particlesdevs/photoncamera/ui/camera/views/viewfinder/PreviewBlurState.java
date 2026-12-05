package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

/** Lifecycle of one blur transition; generations drop stale snapshot callbacks. */
final class PreviewBlurState {
    private boolean frameSeen;
    private boolean active;
    private boolean shown;
    private int generation;

    /** Returns the transition generation, or -1 when there is nothing to blur or one is running. */
    int begin() {
        if (!frameSeen || active) return -1;
        active = true;
        shown = false;
        return ++generation;
    }

    /** True when the snapshot still belongs to the running transition and may be displayed. */
    boolean snapshotReady(int gen) {
        if (!active || gen != generation) return false;
        shown = true;
        return true;
    }

    /** Ends the transition; returns true when a blurred snapshot has to be faded out. */
    boolean end() {
        boolean fade = shown;
        active = false;
        shown = false;
        generation++;
        return fade;
    }

    void frameObserved() {
        frameSeen = true;
    }

    /** The preview surface was lost, so the next transition has no frame to freeze. */
    void reset() {
        frameSeen = false;
        end();
    }

    boolean isActive() {
        return active;
    }
}
