package com.particlesdevs.photoncamera.capture;

/** Exposure clamp for the fixed panorama exposure. */
final class PanoramaExposure {
    private PanoramaExposure() {}

    /** Caps the shutter and moves the lost light into ISO, within the sensor maximum. */
    static long[] limit(long exposureNs, long iso, long maxExposureNs, long maxIso) {
        if (exposureNs <= maxExposureNs) return new long[]{exposureNs, Math.min(iso, maxIso)};
        long scaled = Math.round(iso * (double) exposureNs / maxExposureNs);
        return new long[]{maxExposureNs, Math.min(scaled, maxIso)};
    }
}
