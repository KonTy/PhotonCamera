package com.particlesdevs.photoncamera.capture;

/** Exposure clamp for the fixed panorama exposure. */
final class PanoramaExposure {
    private PanoramaExposure() {}

    /** At 16 degrees/s on a 1920-pixel portrait frame, 1/400 s smears about 1.3 pixels.
     * Relax the cap in low light rather than asking for ISO beyond the sensor range. */
    static long[] sweep(long time, int iso, long minNs, int maxIso) {
        long isoFloor = (long) Math.ceil(time * (double) iso / maxIso);
        return limit(time, iso, Math.max(minNs, Math.max(2_500_000L, isoFloor)), maxIso);
    }

    /** Caps the shutter and moves the lost light into ISO, within the sensor maximum. */
    static long[] limit(long exposureNs, long iso, long maxExposureNs, long maxIso) {
        if (exposureNs <= maxExposureNs) return new long[]{exposureNs, Math.min(iso, maxIso)};
        long scaled = Math.round(iso * (double) exposureNs / maxExposureNs);
        return new long[]{maxExposureNs, Math.min(scaled, maxIso)};
    }
}
