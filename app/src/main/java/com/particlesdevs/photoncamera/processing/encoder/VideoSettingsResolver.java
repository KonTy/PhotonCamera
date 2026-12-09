package com.particlesdevs.photoncamera.processing.encoder;

import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Combo;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Dimension;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Kind;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Options;

import java.util.List;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;

/**
 * The single video settings resolver. The user's last pick always wins and is remembered as
 * <i>requested</i>; the other settings are adjusted to the highest compatible values and exposed as
 * <i>effective</i>. Requested values are never overwritten by adjustments, so choosing a
 * compatible setting later brings the earlier requests back. Bitrate is clamped to the encoder
 * range and Auto framing at 8K records a 4K crop, both silently reflected in the effective state.
 */
public final class VideoSettingsResolver {
    public static final String FOUR_K = "3840x2160";

    public static final class Outcome {
        public final Kind kind;
        public final Combo requested, effective;
        public final List<String> changes;

        Outcome(Kind kind, Combo requested, Combo effective, List<String> changes) {
            this.kind = kind;
            this.requested = requested;
            this.effective = effective;
            this.changes = changes;
        }
    }

    private final Options options;
    private final Predicate<Combo> verified, advertised;
    private final IntUnaryOperator bitrateClamp;
    private Combo requested;
    private Combo effective;
    private boolean autoFrame;

    public VideoSettingsResolver(Combo initial, Options options, Predicate<Combo> verified,
                                 Predicate<Combo> advertised, IntUnaryOperator bitrateClamp) {
        this.options = options;
        this.verified = verified;
        this.advertised = advertised;
        this.bitrateClamp = bitrateClamp;
        this.requested = initial;
        this.effective = settle(initial, Dimension.RESOLUTION).combo;
    }

    public Combo requested() { return requested; }

    public Combo effective() { return effective; }

    public boolean autoFrame() { return autoFrame; }

    /** Auto framing is only active when picked explicitly; at 8K the recorded output is 4K. */
    public void setAutoFrame(boolean on) { autoFrame = on; }

    public String outputResolution() {
        return autoFrame && VideoCodecSupport.isEightKOutput(effective.resolution) ? FOUR_K : effective.resolution;
    }

    /** Previews what picking {@code value} would do without changing any state. */
    public Outcome preview(Dimension dimension, Object value) {
        Combo wanted = VideoPickResolver.with(requested, dimension, value);
        VideoPickResolver.Result r = settle(wanted, dimension);
        return new Outcome(r.kind, wanted, r.combo, r.changes);
    }

    /** Applies a pick (the user confirmed any dialog): the pick becomes requested and wins. */
    public Outcome choose(Dimension dimension, Object value) {
        Outcome o = preview(dimension, value);
        requested = o.requested;
        effective = o.effective;
        return o;
    }

    private VideoPickResolver.Result settle(Combo wanted, Dimension fixed) {
        int mbps = bitrateClamp == null || fixed == Dimension.BITRATE ? wanted.mbps
                : bitrateClamp.applyAsInt(wanted.mbps);
        Combo base = new Combo(wanted.resolution, wanted.fps, wanted.color, wanted.codec, mbps);
        VideoPickResolver.Result r = VideoPickResolver.resolve(base, fixed, valueOf(base, fixed),
                options, verified, advertised);
        Combo c = r.combo;
        if (bitrateClamp != null && c.mbps != bitrateClamp.applyAsInt(c.mbps))
            c = new Combo(c.resolution, c.fps, c.color, c.codec, bitrateClamp.applyAsInt(c.mbps));
        return new VideoPickResolver.Result(r.kind, c, describeAgainst(wanted, c));
    }

    private static Object valueOf(Combo c, Dimension d) {
        switch (d) {
            case RESOLUTION: return c.resolution;
            case FPS: return c.fps;
            case COLOR: return c.color;
            case CODEC: return c.codec;
            default: return c.mbps;
        }
    }

    private static List<String> describeAgainst(Combo wanted, Combo result) {
        List<String> out = new java.util.ArrayList<>();
        if (!wanted.resolution.equals(result.resolution)) out.add("Resolution: " + result.resolution);
        if (wanted.fps != result.fps) out.add("FPS: " + result.fps);
        if (!wanted.color.equals(result.color)) out.add("Color: " + result.color);
        if (!wanted.codec.equals(result.codec)) out.add("Codec: " + result.codec);
        if (wanted.mbps != result.mbps) out.add("Bitrate: " + result.mbps + " Mbit/s");
        return out;
    }
}
