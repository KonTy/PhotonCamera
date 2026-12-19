package com.particlesdevs.photoncamera.processing.encoder;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Resolves a video menu pick against the current combo. Options are never disabled: an
 * incompatible pick moves the other settings to the highest compatible verified values, or,
 * when no verified combo exists, offers Video Lab with the highest advertised values.
 */
public final class VideoPickResolver {
    public enum Dimension { RESOLUTION, FPS, COLOR, CODEC, BITRATE }
    public enum Kind { DIRECT, VERIFIED, LAB }

    public static final class Combo {
        public final String resolution, color, codec;
        public final int fps, mbps;

        public Combo(String resolution, int fps, String color, String codec, int mbps) {
            this.resolution = resolution;
            this.fps = fps;
            this.color = color;
            this.codec = codec;
            this.mbps = mbps;
        }

        @Override public boolean equals(Object o) {
            if (!(o instanceof Combo)) return false;
            Combo c = (Combo) o;
            return fps == c.fps && mbps == c.mbps && resolution.equals(c.resolution)
                    && color.equals(c.color) && codec.equals(c.codec);
        }

        @Override public int hashCode() { return Objects.hash(resolution, fps, color, codec, mbps); }

        @Override public String toString() {
            return resolution + " " + fps + " fps " + color + " " + codec + " " + mbps + " Mbit/s";
        }
    }

    /** Ordered highest first for each dimension. */
    public static final class Options {
        public final List<String> resolutions, colors, codecs;
        public final List<Integer> fps, mbps;

        public Options(List<String> resolutions, List<Integer> fps, List<String> colors,
                       List<String> codecs, List<Integer> mbps) {
            this.resolutions = resolutions;
            this.fps = fps;
            this.colors = colors;
            this.codecs = codecs;
            this.mbps = mbps;
        }
    }

    public static final class Result {
        public final Kind kind;
        public final Combo combo;
        public final List<String> changes;

        Result(Kind kind, Combo combo, List<String> changes) {
            this.kind = kind;
            this.combo = combo;
            this.changes = changes;
        }
    }

    private VideoPickResolver() {}

    public static Combo with(Combo base, Dimension dimension, Object value) {
        switch (dimension) {
            case RESOLUTION: return new Combo((String) value, base.fps, base.color, base.codec, base.mbps);
            case FPS: return new Combo(base.resolution, (Integer) value, base.color, base.codec, base.mbps);
            case COLOR: return new Combo(base.resolution, base.fps, (String) value, base.codec, base.mbps);
            case CODEC: return new Combo(base.resolution, base.fps, base.color, (String) value, base.mbps);
            default: return new Combo(base.resolution, base.fps, base.color, base.codec, (Integer) value);
        }
    }

    /** @param verified combos known to record correctly; @param advertised combos the camera advertises. */
    public static Result resolve(Combo current, Dimension dimension, Object value, Options options,
                                 Predicate<Combo> verified, Predicate<Combo> advertised) {
        Combo picked = with(current, dimension, value);
        if (verified.test(picked)) return new Result(Kind.DIRECT, picked, new ArrayList<>());
        Combo best = highest(picked, dimension, options, verified);
        if (best != null) return new Result(Kind.VERIFIED, best, describe(picked, best));
        Combo lab = highest(picked, dimension, options, advertised);
        if (lab == null) lab = picked;
        return new Result(Kind.LAB, lab, describe(picked, lab));
    }

    private static Combo highest(Combo picked, Dimension dimension, Options o, Predicate<Combo> ok) {
        for (String r : dimension == Dimension.RESOLUTION ? List.of(picked.resolution) : o.resolutions)
            for (int f : dimension == Dimension.FPS ? List.of(picked.fps) : o.fps)
                for (String c : dimension == Dimension.COLOR ? List.of(picked.color) : o.colors)
                    for (String k : dimension == Dimension.CODEC ? List.of(picked.codec) : o.codecs)
                        for (int b : dimension == Dimension.BITRATE ? List.of(picked.mbps) : o.mbps) {
                            Combo candidate = new Combo(r, f, c, k, b);
                            if (ok.test(candidate)) return candidate;
                        }
        return null;
    }

    private static List<String> describe(Combo picked, Combo result) {
        List<String> out = new ArrayList<>();
        if (!java.util.Objects.equals(picked.resolution, result.resolution)) out.add("Resolution: " + result.resolution);
        if (picked.fps != result.fps) out.add("FPS: " + result.fps);
        if (!java.util.Objects.equals(picked.color, result.color)) out.add("Color: " + result.color);
        if (!java.util.Objects.equals(picked.codec, result.codec)) out.add("Codec: " + result.codec);
        if (picked.mbps != result.mbps) out.add("Bitrate: " + result.mbps + " Mbit/s");
        return out;
    }
}
