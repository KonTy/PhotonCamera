package com.particlesdevs.photoncamera.ui.camera.viewmodel;

/** Lets a fast preview thumbnail show only until the final saved-image thumbnail takes over. */
final class QuickThumbGate {
    private boolean finalRequested = true;

    /** New shot: a quick thumb is allowed until finalRequested(). */
    synchronized void begin() {
        finalRequested = false;
    }

    synchronized boolean allowed() {
        return !finalRequested;
    }

    synchronized void finalRequested() {
        finalRequested = true;
    }
}
