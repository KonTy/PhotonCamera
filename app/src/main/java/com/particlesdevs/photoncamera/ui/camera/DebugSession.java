package com.particlesdevs.photoncamera.ui.camera;

/** Everything a debug broadcast changes for one test session; released together on stop or a failed start. */
final class DebugSession {
    final DebugFocusOverride focus = new DebugFocusOverride();
    final DebugSessionOverrides overrides = new DebugSessionOverrides();

    /** Restores only what this session overrode; returns the number of restored preferences. */
    int release() {
        focus.restore();
        return overrides.restoreAll();
    }
}
