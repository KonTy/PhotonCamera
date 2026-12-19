package com.particlesdevs.photoncamera.processing.panorama;

/**
 * Peak native memory estimate for the full-resolution OpenCV spherical stitch
 * (compositing at original resolution, multi-band blending).
 */
public final class PanoramaMemoryBudget {
    /** Decoded BGR inputs are all resident at once. */
    static final double INPUT_BYTES_PER_PIXEL = 3d;
    /** Blender pyramids (16-bit colour + weights) over the output canvas. */
    static final double BLEND_BYTES_PER_CANVAS_PIXEL = 13.3d;
    /** One warped frame (16-bit colour + mask) is alive during compositing. */
    static final double WARP_BYTES_PER_FRAME_PIXEL = 7d;
    static final double FINAL_BYTES_PER_CANVAS_PIXEL = 3d;
    /** Spherical projection stretches the canvas beyond the summed unique area. */
    static final double SPHERICAL_STRETCH = 1.1d;
    /** Peak the stitch may use before it is refused instead of risking the low-memory killer. */
    public static final long DEFAULT_LIMIT_BYTES = 3_500L * 1024L * 1024L;

    private PanoramaMemoryBudget() {}

    public static long canvasPixels(int frames, long frameWidth, long frameHeight,
                                    int overlapPercent) {
        if (frames < 1 || frameWidth < 1 || frameHeight < 1)
            throw new IllegalArgumentException("Frame count and size must be positive");
        double unique = 1d + (frames - 1) * (1d - overlapPercent / 100d);
        return Math.round(unique * frameWidth * frameHeight * SPHERICAL_STRETCH);
    }

    public static long estimatePeakBytes(int frames, long frameWidth, long frameHeight,
                                         int overlapPercent) {
        long framePixels = frameWidth * frameHeight;
        long canvas = canvasPixels(frames, frameWidth, frameHeight, overlapPercent);
        double total = framePixels * frames * INPUT_BYTES_PER_PIXEL
                + framePixels * WARP_BYTES_PER_FRAME_PIXEL
                + canvas * (BLEND_BYTES_PER_CANVAS_PIXEL + FINAL_BYTES_PER_CANVAS_PIXEL);
        return Math.round(total);
    }

    public static boolean fits(int frames, long frameWidth, long frameHeight,
                               int overlapPercent, long limitBytes) {
        return estimatePeakBytes(frames, frameWidth, frameHeight, overlapPercent) <= limitBytes;
    }

    /** Largest frame count (>= 1) whose peak stays within the limit; 0 when even one frame is too big. */
    public static int maxFrames(long frameWidth, long frameHeight, int overlapPercent,
                                int frameCap, long limitBytes) {
        int best = 0;
        for (int count = 1; count <= frameCap; count++) {
            if (!fits(count, frameWidth, frameHeight, overlapPercent, limitBytes)) break;
            best = count;
        }
        return best;
    }
}
