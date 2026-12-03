package com.particlesdevs.photoncamera.processing.modes;

/** Chooses a high-speed capture range from CameraCharacteristics' high-speed FPS ranges (each {min,max}). */
public final class SlowMoPlan {
    private SlowMoPlan() {}

    /** Returns the fixed-fps range {fps,fps} with the highest fps <= wantedFps, or null if none (mode must be hidden). */
    public static int[] pick(int[][] ranges, int wantedFps) {
        int best = -1;
        for (int[] r : ranges) if (r[0] == r[1] && r[1] <= wantedFps && r[1] > best && r[1] >= 60) best = r[1];
        return best < 0 ? null : new int[]{best, best};
    }

    public static boolean supported(int[][] ranges) { return pick(ranges, Integer.MAX_VALUE) != null; }

    /** Slowdown factor when played back at playbackFps. */
    public static double slowdown(int captureFps, int playbackFps) { return captureFps / (double) playbackFps; }
}
