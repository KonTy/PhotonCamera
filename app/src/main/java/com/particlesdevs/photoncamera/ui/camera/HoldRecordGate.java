package com.particlesdevs.photoncamera.ui.camera;

/** Ownership of a hold-to-record press: only the press that started a recording may stop it on release. */
final class HoldRecordGate {
    private int generation;
    private boolean held;
    private int attempt;

    /** A hold began; returns the token a delayed start must present. */
    synchronized int begin() {
        held = true;
        attempt = 0;
        return ++generation;
    }

    /** True only while the originating press is still down and nothing cancelled it. */
    synchronized boolean mayStart(int token) {
        return held && attempt == 0 && token == generation;
    }

    /** Binds the press to the controller's actual recording attempt; 0 (rejected start) binds nothing. */
    synchronized void bindAttempt(int token, int videoGeneration) {
        if (mayStart(token)) attempt = videoGeneration;
    }

    /** Finger lifted or gesture cancelled. Returns the owned attempt generation to stop, or 0. */
    synchronized int release() {
        int owned = held ? attempt : 0;
        held = false;
        attempt = 0;
        generation++;
        return owned;
    }

    /** Pause, destroy or mode change: drop any pending start and any ownership. */
    synchronized void cancel() {
        held = false;
        attempt = 0;
        generation++;
    }
}
