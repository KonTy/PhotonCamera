package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Combo;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Dimension;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Kind;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Options;

import java.util.List;
import java.util.function.Predicate;
import org.junit.Test;

public class VideoSettingsResolverTest {
    private static final String K8 = "7680x4320", K4 = "3840x2160";
    private final Options options = new Options(List.of(K8, K4), List.of(120, 60, 30),
            List.of("sdr10", "sdr8"), List.of("hevc", "avc"), List.of(200, 100, 50));
    private final Predicate<Combo> verified = c ->
            !(c.codec.equals("avc") && c.color.equals("sdr10"))
                    && !(c.resolution.equals(K8) && (c.fps > 60 || c.mbps > 200 || c.codec.equals("avc")));
    private final Predicate<Combo> advertised = c -> true;

    private VideoSettingsResolver resolver(Combo start) {
        return new VideoSettingsResolver(start, options, verified, advertised, m -> Math.min(m, 200));
    }

    @Test public void lastPickWinsAndOthersAdjustToHighestCompatible() {
        VideoSettingsResolver r = resolver(new Combo(K4, 120, "sdr8", "avc", 50));
        VideoSettingsResolver.Outcome o = r.choose(Dimension.RESOLUTION, K8);
        assertEquals(Kind.VERIFIED, o.kind);
        assertEquals(new Combo(K8, 60, "sdr10", "hevc", 200), r.effective());
        assertEquals(K8, r.effective().resolution);
    }

    @Test public void requestedValuesComeBackWhenTheConflictIsLifted() {
        VideoSettingsResolver r = resolver(new Combo(K4, 120, "sdr8", "avc", 50));
        r.choose(Dimension.RESOLUTION, K8);
        assertEquals(120, r.requested().fps);
        assertEquals(60, r.effective().fps);
        r.choose(Dimension.RESOLUTION, K4);
        assertEquals(new Combo(K4, 120, "sdr8", "avc", 50), r.effective());
    }

    @Test public void explicitLaterPickOverridesEarlierRequest() {
        VideoSettingsResolver r = resolver(new Combo(K4, 120, "sdr8", "avc", 50));
        r.choose(Dimension.RESOLUTION, K8);
        r.choose(Dimension.FPS, 30);
        r.choose(Dimension.RESOLUTION, K4);
        assertEquals(30, r.effective().fps);
    }

    @Test public void previewDoesNotChangeState() {
        VideoSettingsResolver r = resolver(new Combo(K4, 60, "sdr8", "hevc", 50));
        Combo before = r.effective();
        r.preview(Dimension.RESOLUTION, K8);
        assertEquals(before, r.effective());
        assertEquals(before, r.requested());
    }

    @Test public void bitrateIsClampedSilentlyToTheEncoderRange() {
        VideoSettingsResolver r = resolver(new Combo(K4, 60, "sdr8", "hevc", 50));
        r.choose(Dimension.BITRATE, 400);
        assertEquals(200, r.effective().mbps);
        assertEquals(400, r.requested().mbps);
    }

    @Test public void autoFrameRecords4kOutputAtEightKOnlyWhenPicked() {
        VideoSettingsResolver r = resolver(new Combo(K8, 60, "sdr8", "hevc", 100));
        assertEquals(K8, r.outputResolution());
        assertFalse(r.autoFrame());
        r.setAutoFrame(true);
        assertEquals(VideoSettingsResolver.FOUR_K, r.outputResolution());
        r.choose(Dimension.RESOLUTION, K4);
        assertEquals(K4, r.outputResolution());
        assertTrue(r.autoFrame());
    }
}
