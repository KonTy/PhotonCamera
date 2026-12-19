package com.particlesdevs.photoncamera.capture;

import androidx.annotation.Nullable;

/** Ensures one failed route can schedule only one safe-camera fallback. */
final class PreviewFallbackLatch {
    @Nullable private String failedRoute;
    @Nullable private String fallbackRoute;

    synchronized boolean begin(@Nullable String failed, @Nullable String fallback) {
        if (failed == null || fallback == null
                || failed.equals(fallback) || fallbackRoute != null) return false;
        failedRoute = failed;
        fallbackRoute = fallback;
        return true;
    }

    synchronized void frameObserved() {
        failedRoute = null;
        fallbackRoute = null;
    }

    synchronized boolean active() {
        return fallbackRoute != null;
    }

    @Nullable synchronized String failedRoute() {
        return failedRoute;
    }

    @Nullable synchronized String fallbackRoute() {
        return fallbackRoute;
    }
}
