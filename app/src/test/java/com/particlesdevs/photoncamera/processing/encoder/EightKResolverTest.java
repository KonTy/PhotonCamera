package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.*;
import org.junit.Test;

public class EightKResolverTest {
    private static final String[] L = {"auto", "24", "30", "60"};

    @Test public void from4k60Avc200MbitBecomesValid8k() {
        EightKResolver.Settings in = new EightKResolver.Settings(false, true, 3, 1, 200);
        EightKResolver.Result r = EightKResolver.toEightK(in, L);
        EightKResolver.Settings s = r.settings;
        assertTrue(VideoCodecSupport.matchesEightKSettings(s.hevc, s.hdr, s.fpsMode, s.sessionType, s.mbps));
        assertEquals(130, s.mbps);
        assertFalse(r.changes.isEmpty());
    }

    @Test public void idempotentAndNoChangesWhenAlreadyValid() {
        EightKResolver.Settings ok = new EightKResolver.Settings(true, false, 2, 0, 80);
        EightKResolver.Result r = EightKResolver.toEightK(ok, L);
        assertEquals(ok, r.settings);
        assertTrue(r.changes.isEmpty());
        assertEquals(r.settings, EightKResolver.toEightK(r.settings, L).settings);
    }

    @Test public void restoreReturnsSavedUnlessUserChangedField() {
        EightKResolver.Settings saved = new EightKResolver.Settings(false, true, 3, 1, 200);
        EightKResolver.Settings entered = EightKResolver.toEightK(saved, L).settings;
        assertEquals(saved, EightKResolver.restore(saved, entered, entered));
        EightKResolver.Settings edited = new EightKResolver.Settings(true, false, 2, 0, 60);
        assertEquals(60, EightKResolver.restore(saved, edited, entered).mbps);
    }

    @Test public void resolvedEightKIsStableOnReapply() {
        EightKResolver.Result first = EightKResolver.toEightK(
                new EightKResolver.Settings(false, true, 3, 1, 150), null);
        EightKResolver.Result again = EightKResolver.toEightK(first.settings, null);
        assertEquals(first.settings, again.settings);
        assertTrue(again.changes.isEmpty());
    }

    @Test public void eightKHevcKeepsUpTo60AndCapsHigherRates() {
        int sixty = VideoModeSupport.modeForFps(60);
        assertEquals(sixty, EightKResolver.capFpsMode("7680x4320", sixty, false));
        assertEquals(VideoModeSupport.modeForFps(30),
                EightKResolver.capFpsMode("7680x4320", VideoModeSupport.modeForFps(120), false));
        assertEquals(sixty, EightKResolver.capFpsMode("3840x2160", sixty, false));
    }

    @Test public void apvKeepsItsFpsAtEightK() {
        int sixty = VideoModeSupport.modeForFps(60);
        assertEquals(sixty, EightKResolver.capFpsMode("7680x4320", sixty, true));
    }

    @Test public void apvAndUnsetFpsAreNotAnnounced() {
        EightKResolver.Settings in = new EightKResolver.Settings(false, false, 0, 0, 0);
        assertTrue(EightKResolver.toEightK(in, L, true).changes.isEmpty());
        assertFalse(EightKResolver.toEightK(in, L, false).changes.isEmpty());
    }

    @Test public void apvAutoBitrateNeverExceedsMenuMaximum() {
        assertEquals(VideoCodecOptions.APV_MAX_MBPS, VideoCodecOptions.apvAutoBitrateMbps(7680, 4320, 30));
    }
}
