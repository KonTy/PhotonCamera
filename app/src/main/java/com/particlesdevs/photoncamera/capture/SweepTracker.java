package com.particlesdevs.photoncamera.capture;

import java.nio.ByteBuffer;

/** Tracks the live luma plane against the last kept frame, without decoding JPEGs. */
final class SweepTracker {
    static final int W = 96, H = 72;
    private byte[] reference, sample = new byte[W * H];

    void reset() { reference = null; }

    void sample(ByteBuffer y, int width, int height, int stride, int pixelStride) {
        int origin = y.position();
        int dx = Math.max(1, width / (W * 4)) * pixelStride;
        int dy = Math.max(1, height / (H * 4)) * stride;
        for (int j = 0; j < H; j++) {
            int row = origin + ((4*j+1) * height / (4*H)) * stride;
            for (int i = 0; i < W; i++) {
                int p = row + ((4*i+1) * width / (4*W)) * pixelStride;
                sample[j*W+i] = (byte) (((y.get(p)&255) + (y.get(p+dx)&255)
                        + (y.get(p+dy)&255) + (y.get(p+dy+dx)&255)) / 4);
            }
        }
    }

    void keep() {
        byte[] old = reference;
        reference = sample;
        sample = old == null ? new byte[W * H] : old;
    }

    /** Fraction travelled along the sensor axis, or NaN for ambiguous/flat scenes. */
    double travel(boolean vertical) {
        if (reference == null) return Double.NaN;
        int best = Integer.MAX_VALUE, zero = 0, offset = 0;
        // Allow a little cross-axis drift. Reject stationary or weak matches rather
        // than letting noise on a blank wall fill the sweep with duplicates.
        for (int along = -14; along <= 14; along++) {
            for (int cross = -2; cross <= 2; cross++) {
                int delta = vertical ? along*W + cross : cross*W + along;
                int error = 0;
                for (int j = 15; j < H-15; j += 2) {
                    for (int i = j*W+15; i < j*W+W-15; i += 2)
                        error += Math.min(48, Math.abs((reference[i]&255) - (sample[i+delta]&255)));
                }
                if (along == 0 && cross == 0) zero = error;
                if (error < best) { best = error; offset = along; }
            }
        }
        return zero > 3000 && best < zero * .76 ? Math.abs(offset) / (double)(vertical ? H : W)
                : Double.NaN;
    }
}
