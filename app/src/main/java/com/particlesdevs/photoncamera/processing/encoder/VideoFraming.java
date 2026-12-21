package com.particlesdevs.photoncamera.processing.encoder;

import android.util.Size;

/** One geometry policy for the picker, finder and recorder. Sizes are sensor-landscape. */
public final class VideoFraming {
    private VideoFraming() {}

    public static String aspect(String resolution) {
        if (VideoCodecSupport.isEightKOutput(resolution)) return "wide";
        Size s = Size.parseSize(resolution);
        double ratio = (double) s.getWidth() / s.getHeight();
        if (Math.abs(ratio - 4.0 / 3) < .01) return "full";
        if (Math.abs(ratio - 2.39) < .01) return "scope";
        return "wide";
    }

    public static Size largest(Size[] sizes, String aspect) {
        Size best = null;
        if (sizes != null) for (Size s : sizes) {
            if (s == null || s.getWidth() > VideoCodecSupport.ENCODER_MAX_EDGE
                    || s.getHeight() > VideoCodecSupport.ENCODER_MAX_EDGE || !aspect.equals(aspect(s.toString()))) continue;
            if (best == null || area(s) > area(best)) best = s;
        }
        return best;
    }

    private static long area(Size s) { return (long) s.getWidth() * s.getHeight(); }

    public static Size preview(Size[] sizes, Size output, long budget) {
        Size best = null;
        // Prefer a near-exact smaller stream. Scope may have no matching stream below 1080p.
        for (Size s : sizes) {
            if (s == null || area(s) > area(output)) continue;
            double ratio = (double) s.getWidth() / s.getHeight();
            if (Math.abs(ratio - (double) output.getWidth() / output.getHeight()) > .006) continue;
            if (best == null || (area(s) <= budget ? area(best) > budget || area(s) > area(best)
                    : area(best) > budget && area(s) < area(best))) best = s;
        }
        return best == null ? null : new Size(best.getHeight(), best.getWidth());
    }
}
