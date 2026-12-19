package com.particlesdevs.photoncamera.capture;

import java.util.List;

/**
 * Ultra HDR (ImageFormat.JPEG_R) still output. The HAL encodes the gain-map JPEG itself, so the
 * size is limited to the JPEG_R sizes the lens advertises; larger resolutions ask to switch.
 */
public final class UltraHdrOutput {
    /** ImageFormat.JPEG_R (API 34). */
    public static final int JPEG_R = 0x1005;

    private UltraHdrOutput() {
    }

    public static int[] largest(int[][] sizes) {
        int[] best = null;
        if (sizes == null) return null;
        for (int[] s : sizes) {
            if (s == null || s.length < 2) continue;
            if (best == null || (long) s[0] * s[1] > (long) best[0] * best[1]) best = s;
        }
        return best;
    }

    private static boolean contains(int[][] sizes, int w, int h) {
        if (sizes == null) return false;
        for (int[] s : sizes) if (s != null && s.length >= 2 && s[0] == w && s[1] == h) return true;
        return false;
    }

    /** Whether the saved photo resolution can be captured as Ultra HDR. */
    public static boolean compatible(String resolution, int[][] jpegR) {
        if (largest(jpegR) == null) return false;
        PhotoResolutionOptions.Parsed p = PhotoResolutionOptions.parse(resolution);
        if (p.maxRes) return false;
        return p.width == 0 || contains(jpegR, p.width, p.height);
    }

    /** Resolution to switch to for Ultra HDR: the largest JPEG_R size when offered, else the default. */
    public static String compatibleResolution(String resolution, int[][] jpegR, List<String> offeredIds) {
        if (compatible(resolution, jpegR)) return resolution;
        int[] big = largest(jpegR);
        if (big == null) return PhotoResolutionOptions.NATIVE;
        String id = big[0] + "x" + big[1];
        return offeredIds != null && offeredIds.contains(id) ? id : PhotoResolutionOptions.NATIVE;
    }

    /** JPEG_R reader size for a compatible resolution; the default size prefers the automatic one. */
    public static int[] readerSize(String resolution, int[][] jpegR, int autoW, int autoH) {
        PhotoResolutionOptions.Parsed p = PhotoResolutionOptions.parse(resolution);
        if (!p.maxRes && p.width > 0 && contains(jpegR, p.width, p.height)) return new int[]{p.width, p.height};
        if (contains(jpegR, autoW, autoH)) return new int[]{autoW, autoH};
        int[] big = largest(jpegR);
        return big == null ? null : new int[]{big[0], big[1]};
    }
}
