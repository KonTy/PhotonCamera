package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.*;

import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Combo;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Dimension;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Options;
import com.particlesdevs.photoncamera.processing.encoder.VideoRules.Verdict;

import java.util.List;
import org.junit.Test;

public class VideoRulesTest {
    private static final String K8 = "7680x4320", K4 = "3840x2160", OPEN_GATE = "4096x3072";
    private final VideoProfile phone = GeneratedVideoProfiles.forModel("PMA110");
    private final VideoProfile other = GeneratedVideoProfiles.forModel("unlisted");

    private static VideoRules.Facts facts(boolean listed, boolean failed, boolean noHighSpeed) {
        return new VideoRules.Facts() {
            @Override public boolean listed(Combo c, boolean recordOnly) { return listed; }
            @Override public boolean probeFailed(Combo c) { return failed; }
            @Override public boolean highSpeedBlocked() { return noHighSpeed; }
        };
    }

    private VideoRules phone(String lens) {
        return new VideoRules(phone, phone.firmware(), lens, facts(false, false, true));
    }

    private VideoRules other(boolean listed) {
        return new VideoRules(other, "other", "0", facts(listed, false, false));
    }

    private static Combo combo(String size, int fps, String color, String codec, int mbps) {
        return new Combo(size, fps, color, codec, mbps);
    }

    @Test public void eightKHdrStaysEightKOnEveryLens() {
        for (String lens : new String[]{"2", "3", "4", "5", null}) {
            Combo wanted = combo(K8, 30, "hdr10", "hevc", 200);
            VideoRules.Plan plan = phone(lens).plan(wanted, Dimension.RESOLUTION, null);
            assertEquals(wanted, plan.combo());
            assertNotEquals(Verdict.CONFLICT, plan.ruling().verdict());
        }
    }

    @Test public void measuredRecorderOnlyRoutePausesThePreview() {
        VideoRules.Ruling ruling = phone("2").evaluate(combo(K8, 30, "hdr10", "hevc", 200));
        assertEquals(Verdict.PROVEN, ruling.verdict());
        assertTrue(ruling.recordOnly());
        assertTrue(phone("2").evaluate(combo(K8, 24, "hdr10", "hevc", 150)).recordOnly());
        assertFalse(phone("2").evaluate(combo(K4, 30, "hdr10", "hevc", 200)).recordOnly());
        assertFalse(phone("2").evaluate(combo(K8, 30, "sdr10", "hevc", 200)).recordOnly());
    }

    @Test public void unlistedModesAreTriedOnlyWithAQuestionUnlessThePhoneIsKnownToDeliverThem() {
        Combo unlisted = combo(OPEN_GATE, 60, "sdr8", "hevc", 100);
        assertEquals(Verdict.TRY, phone("3").evaluate(unlisted).verdict());
        assertEquals(Verdict.UNLISTED, other(false).evaluate(unlisted).verdict());
        assertEquals(Verdict.LISTED, other(true).evaluate(unlisted).verdict());
        assertEquals(unlisted, other(false).plan(unlisted, Dimension.FPS, null).combo());
    }

    @Test public void earlierFailureKeepsThePickAndAsks() {
        Combo failed = combo(K8, 60, "hdr10", "hevc", 200);
        VideoRules.Plan plan = phone("4").plan(failed, Dimension.FPS, null);
        assertEquals(failed, plan.combo());
        assertEquals(Verdict.FAILED_BEFORE, plan.ruling().verdict());
        VideoRules probed = new VideoRules(other, "other", "0", facts(true, true, false));
        assertEquals(Verdict.FAILED_BEFORE, probed.evaluate(combo(K4, 60, "sdr8", "hevc", 100)).verdict());
    }

    @Test public void onlyImpossibleSettingsChangeAndThePickStays() {
        VideoRules rules = phone("2");
        assertEquals(combo(K4, 30, "sdr10", "hevc", 50),
                rules.fit(combo(K4, 30, "sdr10", "avc", 50), Dimension.COLOR));
        assertEquals(combo(K4, 30, "sdr8", "avc", 50),
                rules.fit(combo(K4, 30, "sdr10", "avc", 50), Dimension.CODEC));
        assertEquals(combo(K8, 60, "sdr8", "hevc", 50),
                rules.fit(combo(K8, 120, "sdr8", "avc", 50), Dimension.RESOLUTION));
        assertEquals(combo(K4, 30, "sdr8", "avc", 50),
                rules.fit(combo(K8, 30, "sdr8", "avc", 50), Dimension.CODEC));
        assertEquals(combo(K8, 30, "sdr8", "hevc", 30),
                rules.fit(combo(K8, 30, "sdr8", "hevc", 15), Dimension.RESOLUTION));
        assertEquals(combo(K4, 30, "sdr8", "hevc", 15),
                rules.fit(combo(K8, 30, "sdr8", "hevc", 15), Dimension.BITRATE));
    }

    @Test public void apvLimitComesFromTheProfile() {
        Combo apv = combo(K8, 60, "sdr10", "apv", 200);
        assertNotEquals(Verdict.CONFLICT, phone("2").evaluate(apv).verdict());
        assertEquals(combo(K8, 30, "sdr10", "apv", 200), other(true).fit(apv, Dimension.CODEC));
        assertEquals(combo(K8, 60, "sdr10", "hevc", 200), other(true).fit(apv, Dimension.FPS));
    }

    @Test public void highSpeedIsNeverOfferedWhereItCrashesTheCamera() {
        assertEquals(Verdict.CONFLICT, phone("3").evaluate(combo("1920x1080", 120, "sdr8", "hevc", 50)).verdict());
        assertEquals(60, phone("3").fit(combo("1920x1080", 120, "sdr8", "hevc", 50), Dimension.FPS).fps);
    }

    @Test public void unlistedHighSpeedMovesToAListedSize() {
        VideoRules rules = new VideoRules(other, "other", "0", new VideoRules.Facts() {
            @Override public boolean listed(Combo c, boolean recordOnly) { return c.resolution.equals("1920x1080"); }
            @Override public boolean highSpeedBlocked() { return false; }
        });
        Options options = new Options(List.of(K4, "1920x1080"), List.of(120), List.of("sdr8"), List.of("hevc"), List.of(50));
        assertEquals(combo("1920x1080", 120, "sdr8", "hevc", 50),
                rules.plan(combo(K4, 120, "sdr8", "hevc", 50), Dimension.FPS, options).combo());
    }

    @Test public void fallbacksGiveUpColorThenSpeedThenSizeAndSkipKnownFailures() {
        List<VideoTrial> steps = phone("2").fallbacks(combo(K8, 60, "hdr10", "hevc", 200), true);
        assertEquals(new VideoTrial(K8, 60, "apv", "hdr10", 200, true), steps.get(0));
        assertEquals(new VideoTrial(K8, 60, "hevc", "sdr10", 200, false), steps.get(1));
        assertEquals(new VideoTrial("1920x1080", 30, "hevc", "sdr8", 50, false), steps.get(steps.size() - 1));
        assertTrue(steps.stream().skip(1).noneMatch(step -> "hdr10".equals(step.color())));
        int fps = 60, area = Integer.MAX_VALUE;
        for (VideoTrial step : steps) {
            assertTrue(step.fps() <= fps && VideoRules.pixels(step.size()) <= area);
            fps = step.fps();
            area = VideoRules.pixels(step.size());
        }
        Combo last = combo("1920x1080", 30, "sdr8", "hevc", 50);
        assertTrue(phone("2").fallbacks(last, false).isEmpty());
    }

    @Test public void oversizeStoredResolutionIsClampedToEightK() {
        assertEquals(K8, VideoCodecSupport.clampVideoResolution("10240x5760"));
        assertEquals(K8, VideoCodecSupport.clampVideoResolution("4320x10240"));
        assertEquals("8192x4320", VideoCodecSupport.clampVideoResolution("8192x4320"));
        assertEquals(K4, VideoCodecSupport.clampVideoResolution(K4));
        assertEquals("7680x4320-forced-50", VideoCodecSupport.clampVideoResolution("7680x4320-forced-50"));
    }

    @Test public void apvAutoBitrateNeverExceedsMenuMaximum() {
        assertEquals(VideoCodecOptions.APV_MAX_MBPS, VideoCodecOptions.apvAutoBitrateMbps(7680, 4320, 30));
    }
}
