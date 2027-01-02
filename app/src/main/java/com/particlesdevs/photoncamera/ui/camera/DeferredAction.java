package com.particlesdevs.photoncamera.ui.camera;

/**
 * One action waiting for the camera: the latest key wins, it has a deadline and it can be
 * cancelled. The action calls {@link #retryLater} again while it still has to wait.
 */
final class DeferredAction {
    static final long RETRY_MS = 150;

    interface Host {
        long now();
        void postDelayed(Runnable r, long delayMillis);
        void remove(Runnable r);
    }

    private final Host host;
    private final long waitMillis;
    private String key;
    private long deadline;
    private Runnable posted;

    DeferredAction(Host host, long waitMillis) {
        this.host = host;
        this.waitMillis = waitMillis;
    }

    /** False once this key has waited too long; nothing is scheduled then. */
    boolean retryLater(String newKey, Runnable retry) {
        long now = host.now();
        if (!newKey.equals(key)) {
            cancel();
            key = newKey;
            deadline = now + waitMillis;
        } else if (now >= deadline) {
            cancel();
            return false;
        }
        if (posted != null) host.remove(posted);
        posted = new Runnable() {
            @Override public void run() {
                if (posted != this) return;
                posted = null;
                retry.run();
                // Not asked for again: the next request starts a fresh wait.
                if (posted == null && newKey.equals(key)) key = null;
            }
        };
        host.postDelayed(posted, RETRY_MS);
        return true;
    }

    boolean pending(String wanted) {
        return posted != null && wanted.equals(key);
    }

    void cancelOthers(String kept) {
        if (key != null && !key.equals(kept)) cancel();
    }

    void cancel() {
        if (posted != null) host.remove(posted);
        posted = null;
        key = null;
    }
}
