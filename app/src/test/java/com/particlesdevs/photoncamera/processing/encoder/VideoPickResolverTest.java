package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Combo;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Dimension;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Kind;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Options;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Result;

import java.util.List;
import java.util.function.Predicate;
import org.junit.Test;

public class VideoPickResolverTest {
    private static final String K8 = "7680x4320", K4 = "3840x2160";
    private final Options options = new Options(List.of(K8, K4), List.of(60, 30, 24),
            List.of("sdr10", "sdr8"), List.of("hevc", "apv", "avc"), List.of(200, 100, 50));

    private final Predicate<Combo> verified = c -> {
        if (c.codec.equals("avc") && !c.color.equals("sdr8")) return false;
        if (c.codec.equals("apv") && (c.fps > 30 || !c.color.equals("sdr10"))) return false;
        if (c.resolution.equals(K8) && c.mbps > 200) return false;
        if (c.mbps > 200) return false;
        return !(c.resolution.equals(K8) && c.fps > 60);
    };
    private final Predicate<Combo> advertised = c -> true;

    private Result pick(Combo now, Dimension d, Object v, Predicate<Combo> ver) {
        return VideoPickResolver.resolve(now, d, v, options, ver, advertised);
    }

    @Test public void eightKPickFrom4k60KeepsCompatibleSettings() {
        Result r = pick(new Combo(K4, 60, "sdr8", "avc", 50), Dimension.RESOLUTION, K8, verified);
        assertEquals(Kind.DIRECT, r.kind);
    }

    @Test public void eightKPickFrom4k60MovesToHighestVerified() {
        Predicate<Combo> strict = verified.and(c -> !c.resolution.equals(K8)
                || (c.codec.equals("hevc") && c.fps <= 60));
        Result r = pick(new Combo(K4, 60, "sdr8", "avc", 50), Dimension.RESOLUTION, K8, strict);
        assertEquals(Kind.VERIFIED, r.kind);
        assertEquals(new Combo(K8, 60, "sdr10", "hevc", 200), r.combo);
        assertTrue(r.changes.contains("Codec: hevc"));
    }

    @Test public void tenBitColorWithEightBitOnlyCodecSwitchesCodec() {
        Result r = pick(new Combo(K4, 30, "sdr8", "avc", 50), Dimension.COLOR, "sdr10", verified);
        assertEquals(Kind.VERIFIED, r.kind);
        assertEquals("sdr10", r.combo.color);
        assertEquals("hevc", r.combo.codec);
        assertEquals(K8, r.combo.resolution);
    }

    @Test public void bitrateAboveCapMovesToLabWhenNothingVerified() {
        Result r = pick(new Combo(K4, 30, "sdr8", "hevc", 50), Dimension.BITRATE, 400, verified);
        assertEquals(Kind.LAB, r.kind);
        assertEquals(400, r.combo.mbps);
        assertEquals(K8, r.combo.resolution);
    }

    @Test public void noVerifiedComboFallsToLabWithHighestAdvertised() {
        Result r = pick(new Combo(K4, 30, "sdr8", "hevc", 50), Dimension.FPS, 120, c -> false);
        assertEquals(Kind.LAB, r.kind);
        assertEquals(120, r.combo.fps);
        assertEquals("hevc", r.combo.codec);
    }
}
