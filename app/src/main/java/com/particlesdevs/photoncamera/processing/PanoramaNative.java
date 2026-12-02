package com.particlesdevs.photoncamera.processing;

final class PanoramaNative {
    static {
        System.loadLibrary("photonPanorama");
    }

    private PanoramaNative() {}

    static native String stitch(String[] sources, long[] captureTimestampsNs,
                                double[] yawDegrees, double[] pitchDegrees, double[] rollDegrees,
                                double fieldOfViewDegrees, String output,
                                int[] progress, int[] cancel, int[] dimensions);
}
