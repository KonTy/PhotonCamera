package com.particlesdevs.photoncamera.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions;
import org.junit.Test;

public class AutoBitrateTest {
    @Test public void hevcAnchors() {
        assertEquals(20, VideoCodecOptions.autoBitrateMbps(1920, 1080, 30, true, false));
        assertEquals(80, VideoCodecOptions.autoBitrateMbps(3840, 2160, 30, true, false), 1);
        assertEquals(120, VideoCodecOptions.autoBitrateMbps(3840, 2160, 60, true, false), 2);
        assertEquals(200, VideoCodecOptions.autoBitrateMbps(7680, 4320, 30, true, false), 2);
    }

    @Test public void codecAndDepthFactors() {
        int hevc = VideoCodecOptions.autoBitrateMbps(3840, 2160, 30, true, false);
        assertEquals(hevc * 1.5, VideoCodecOptions.autoBitrateMbps(3840, 2160, 30, false, false), 1);
        assertEquals(hevc * 1.2, VideoCodecOptions.autoBitrateMbps(3840, 2160, 30, true, true), 1);
        assertTrue(VideoCodecOptions.autoBitrateMbps(320, 240, 30, true, false) >= 8);
    }
}
