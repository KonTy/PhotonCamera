package com.particlesdevs.photoncamera.processing.eis;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure resolver for "Super steady" video: the gyro stabiliser needs crop headroom and a
 * bounded GPU/memory budget, so selecting it moves resolution/fps/colour to the nearest
 * supported combination instead of disabling options. Mirrors {@code EightKResolver}.
 */
public final class SuperSteadyResolver {
    public static final int MAX_WIDTH = 3840, MAX_HEIGHT = 2160, MAX_FPS = 30;

    private SuperSteadyResolver() {}

    public static final class Settings {
        public final String resolution;
        public final int fps;
        public final boolean hdr, lab;

        public Settings(String resolution, int fps, boolean hdr, boolean lab) {
            this.resolution = resolution;
            this.fps = fps;
            this.hdr = hdr;
            this.lab = lab;
        }

        @Override public boolean equals(Object o) {
            if (!(o instanceof Settings)) return false;
            Settings s = (Settings) o;
            return java.util.Objects.equals(resolution, s.resolution) && fps == s.fps
                    && hdr == s.hdr && lab == s.lab;
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(resolution, fps, hdr, lab);
        }
    }

    public static final class Result {
        public final Settings settings;
        public final List<String> changes;

        Result(Settings settings, List<String> changes) {
            this.settings = settings;
            this.changes = changes;
        }
    }

    /** True when Super steady can run with these video settings. */
    public static boolean fits(Settings s) {
        int[] size = parse(s.resolution);
        return size != null && (long) size[0] * size[1] <= (long) MAX_WIDTH * MAX_HEIGHT
                && s.fps <= MAX_FPS && !s.hdr && !s.lab;
    }

    public static Result toSuperSteady(Settings in) {
        List<String> changes = new ArrayList<>();
        String resolution = in.resolution;
        int[] size = parse(in.resolution);
        if (size == null || (long) size[0] * size[1] > (long) MAX_WIDTH * MAX_HEIGHT) {
            resolution = MAX_WIDTH + "x" + MAX_HEIGHT;
            changes.add("resolution " + in.resolution + "\u21924K");
        }
        int fps = in.fps;
        if (fps > MAX_FPS) {
            fps = MAX_FPS;
            changes.add("fps " + in.fps + "\u219230");
        }
        if (in.hdr) changes.add("HDR\u2192SDR");
        if (in.lab) changes.add("Lab off");
        return new Result(new Settings(resolution, fps, false, false), changes);
    }

    /** Short label of a video size: 8K, 4K, 1080p, 720p, else WxH. */
    public static String resolutionLabel(String resolution) {
        int[] size = parse(resolution);
        if (size == null) return String.valueOf(resolution);
        int h = Math.min(size[0], size[1]);
        if (h == 4320) return "8K";
        if (h == 2160) return "4K";
        if (h == 1080 || h == 720) return h + "p";
        return size[0] + "x" + size[1];
    }

    /** Neutral confirmation of the resulting mode, e.g. "Super Steady on \u00b7 4K30". */
    public static String summary(String name, String resolution, int fps) {
        return name + " on \u00b7 " + resolutionLabel(resolution) + fps;
    }

    private static int[] parse(String resolution) {
        if (resolution == null) return null;
        String[] p = resolution.split("x");
        if (p.length != 2) return null;
        try {
            return new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim())};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
