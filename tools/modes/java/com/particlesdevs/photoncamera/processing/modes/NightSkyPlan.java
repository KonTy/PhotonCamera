package com.particlesdevs.photoncamera.processing.modes;

/** Exposure planning for astro shots: NPF rule (max sharp-star exposure), stack count and total integration. */
public final class NightSkyPlan {
    private NightSkyPlan() {}

    /** NPF rule: t = (35*N + 30*p) / f, with N f-number, p pixel pitch in micrometres, f focal length in mm (35 mm equivalent not needed). */
    public static double maxExposureSeconds(double fNumber, double pixelPitchUm, double focalLengthMm) {
        return (35.0 * fNumber + 30.0 * pixelPitchUm) / focalLengthMm;
    }

    /** Frames needed to reach a total integration time, with each frame capped by the NPF limit and the sensor's max exposure. */
    public static int framesFor(double totalSeconds, double frameSeconds) { return (int) Math.ceil(totalSeconds / frameSeconds); }

    public static double clampExposure(double wantedSec, double npfSec, double sensorMaxSec) { return Math.min(wantedSec, Math.min(npfSec, sensorMaxSec)); }

    /** SNR gain of stacking n equal frames with read-noise-limited sky: sqrt(n). */
    public static double stackSnrGain(int n) { return Math.sqrt(n); }

    /** Star-trail length in pixels for an exposure (Earth rotation 15 deg/h at the celestial equator). */
    public static double trailPixels(double exposureSec, double focalPx) { return Math.toRadians(15.0 / 3600.0) * exposureSec * focalPx; }
}
