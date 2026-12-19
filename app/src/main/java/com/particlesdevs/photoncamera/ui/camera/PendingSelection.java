package com.particlesdevs.photoncamera.ui.camera;

/** One queued setting change: the latest request wins and is applied when the session is idle. */
final class PendingSelection<F> {
    interface Env<F> {
        boolean idle();
        boolean recording();
        void apply(F field, String value);
        void failed(boolean recording);
    }

    static final int MAX_TRIES = 60;
    private F field;
    private String value;
    private int tries;

    void queue(F f, String v) {
        field = f;
        value = v;
        tries = 0;
    }

    boolean pending() {
        return field != null;
    }

    void clear() {
        field = null;
    }

    /** Returns true while another poll is needed. */
    boolean poll(Env<F> env) {
        if (field == null) return false;
        if (env.idle()) {
            F f = field;
            String v = value;
            field = null;
            env.apply(f, v);
            return false;
        }
        if (env.recording() || ++tries > MAX_TRIES) {
            field = null;
            env.failed(env.recording());
            return false;
        }
        return true;
    }
}
