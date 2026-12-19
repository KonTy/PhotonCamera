package com.particlesdevs.photoncamera.capture;

public record NightSkyTimelapseCapability(
        boolean available,
        NightSkyTimelapsePlan plan,
        int recommendedFrameCount,
        long recommendedIntervalMillis,
        long minimumExposureNs,
        long maximumExposureNs,
        int minimumIso,
        int maximumIso,
        String focusOwner,
        String reason) {
    public NightSkyTimelapseCapability {
        if (available && plan == null)
            throw new IllegalArgumentException("Available Night-sky mode needs a plan");
        if (!available && reason == null)
            throw new IllegalArgumentException("Unavailable Night-sky mode needs a reason");
    }
}
