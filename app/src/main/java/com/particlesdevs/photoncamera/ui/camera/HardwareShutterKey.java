package com.particlesdevs.photoncamera.ui.camera;

/**
 * KEYCODE_CAMERA behaves like the on-screen shutter: letting go takes the shot, and holding in
 * Photo mode records video until release.
 */
final class HardwareShutterKey {
    static final long HOLD_MS = 500;

    interface Host {
        void postDelayed(Runnable r, long delayMillis);
        void remove(Runnable r);
        void takeShot();
        /** False when the current mode has no hold action. */
        boolean startHold();
        void endHold();
    }

    private final Host host;
    private boolean down;
    private boolean holding;

    private final Runnable hold = new Runnable() {
        @Override public void run() {
            if (down) holding = host.startHold();
        }
    };

    HardwareShutterKey(Host host) {
        this.host = host;
    }

    void onKey(boolean pressed, int repeatCount, boolean canceled) {
        if (pressed) {
            if (repeatCount != 0 || down) return;
            down = true;
            holding = false;
            host.postDelayed(hold, HOLD_MS);
            return;
        }
        if (!down) return;
        down = false;
        host.remove(hold);
        if (holding) {
            holding = false;
            host.endHold();
        } else if (!canceled) {
            host.takeShot();
        }
    }

    /** Leaving the camera: nothing fires, and a hold recording is ended. */
    void reset() {
        onKey(false, 0, true);
    }
}
