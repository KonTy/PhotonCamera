package com.particlesdevs.photoncamera.capture;

import android.os.Handler;

import java.util.Objects;

/** One active first-render deadline; a rendered frame cancels it exactly once. */
final class PreviewFrameWatchdog {
    private Handler handler;
    private Runnable pending;
    private long generation;

    void arm(Handler handler, long timeoutMs, Runnable onTimeout) {
        cancel();
        this.handler = Objects.requireNonNull(handler, "handler");
        final long armedGeneration = ++generation;
        Runnable deadline = () -> {
            if (pending == null || armedGeneration != generation) return;
            pending = null;
            onTimeout.run();
        };
        pending = deadline;
        if (!handler.postDelayed(deadline, timeoutMs)) {
            pending = null;
            this.handler = null;
        }
    }

    void frameObserved() {
        cancel();
    }

    void cancel() {
        generation++;
        if (handler != null && pending != null) {
            handler.removeCallbacks(pending);
        }
        pending = null;
        handler = null;
    }

    boolean active() {
        return pending != null;
    }
}
