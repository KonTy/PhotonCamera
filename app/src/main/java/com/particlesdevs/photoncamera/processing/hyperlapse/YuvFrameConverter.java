package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.nio.ByteBuffer;

/** Converts a decoded YUV 4:2:0 frame to scaled, rotated ARGB without any platform dependency. */
final class YuvFrameConverter {
    static final int STANDARD_BT709 = 1;
    static final int STANDARD_BT601 = 2;
    static final int STANDARD_BT2020 = 6;

    private YuvFrameConverter() {}

    /**
     * @param rotation clockwise display rotation in degrees: 0, 90, 180 or 270
     * @return width * height ARGB pixels of the display-oriented frame
     */
    static int[] toArgb(ByteBuffer y, int yRowStride, int yPixelStride,
                        ByteBuffer u, ByteBuffer v, int uvRowStride, int uvPixelStride,
                        int srcWidth, int srcHeight, int rotation,
                        int standard, boolean fullRange, int width, int height) {
        double kr, kb;
        if (standard == STANDARD_BT601) { kr = 0.299; kb = 0.114; }
        else if (standard == STANDARD_BT2020) { kr = 0.2627; kb = 0.0593; }
        else { kr = 0.2126; kb = 0.0722; }
        double kg = 1 - kr - kb;
        double yScale = fullRange ? 1.0 : 255.0 / 219.0;
        double yOffset = fullRange ? 0 : 16;
        double cScale = fullRange ? 1.0 : 255.0 / 224.0;
        double rv = 2 * (1 - kr) * cScale;
        double bu = 2 * (1 - kb) * cScale;
        double gu = bu * kb / kg;
        double gv = rv * kr / kg;
        boolean quarter = rotation == 90 || rotation == 270;
        int displaySrcW = quarter ? srcHeight : srcWidth;
        int displaySrcH = quarter ? srcWidth : srcHeight;
        int sx = Math.max(1, Math.min(4, (int) Math.ceil((double) displaySrcW / width)));
        int sy = Math.max(1, Math.min(4, (int) Math.ceil((double) displaySrcH / height)));
        int[] out = new int[width * height];
        for (int dy = 0; dy < height; dy++) {
            for (int dx = 0; dx < width; dx++) {
                double r = 0, g = 0, b = 0;
                for (int j = 0; j < sy; j++) {
                    double vv = (dy + (j + 0.5) / sy) / height;
                    for (int i = 0; i < sx; i++) {
                        double uu = (dx + (i + 0.5) / sx) / width;
                        double fx, fy;
                        switch (rotation) {
                            case 90 -> { fx = vv; fy = 1 - uu; }
                            case 180 -> { fx = 1 - uu; fy = 1 - vv; }
                            case 270 -> { fx = 1 - vv; fy = uu; }
                            default -> { fx = uu; fy = vv; }
                        }
                        int px = Math.min(srcWidth - 1, (int) (fx * srcWidth));
                        int py = Math.min(srcHeight - 1, (int) (fy * srcHeight));
                        int yy = y.get(py * yRowStride + px * yPixelStride) & 0xff;
                        int cIndex = (py >> 1) * uvRowStride + (px >> 1) * uvPixelStride;
                        double cb = (u.get(cIndex) & 0xff) - 128;
                        double cr = (v.get(cIndex) & 0xff) - 128;
                        double lum = (yy - yOffset) * yScale;
                        r += lum + rv * cr;
                        g += lum - gu * cb - gv * cr;
                        b += lum + bu * cb;
                    }
                }
                double n = sx * sy;
                out[dy * width + dx] = 0xff000000 | clamp(r / n) << 16 | clamp(g / n) << 8 | clamp(b / n);
            }
        }
        return out;
    }

    private static int clamp(double value) {
        return value <= 0 ? 0 : value >= 255 ? 255 : (int) (value + 0.5);
    }
}
