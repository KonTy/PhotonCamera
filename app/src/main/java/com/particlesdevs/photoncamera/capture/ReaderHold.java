package com.particlesdevs.photoncamera.capture;

/** Closes an ImageReader only once nobody reads its images: closing it frees their memory. */
final class ReaderHold {
    private final Runnable close;
    private int users;
    private boolean closing, closed;

    ReaderHold(Runnable close) {
        this.close = close;
    }

    synchronized void retain() {
        users++;
    }

    void release() {
        synchronized (this) {
            users--;
            if (!claimClose()) return;
        }
        close.run();
    }

    void close() {
        synchronized (this) {
            closing = true;
            if (!claimClose()) return;
        }
        close.run();
    }

    private boolean claimClose() {
        if (!closing || closed || users > 0) return false;
        closed = true;
        return true;
    }
}
