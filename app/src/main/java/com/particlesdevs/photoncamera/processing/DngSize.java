package com.particlesdevs.photoncamera.processing;

/** Sanity bound for written DNGs, kept free of the native library for unit tests. */
final class DngSize {
    private DngSize() {
    }

    /** Smallest plausible DNG holding pixels: uncompressed is at least 10 bits per pixel. */
    static long minimumBytes(int width, int height, boolean compressed) {
        return (long) width * height / (compressed ? 64 : 2);
    }
}
