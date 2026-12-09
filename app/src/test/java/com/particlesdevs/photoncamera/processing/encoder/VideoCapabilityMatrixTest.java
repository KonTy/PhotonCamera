package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.*;

import org.junit.Test;

import com.particlesdevs.photoncamera.processing.encoder.VideoCapabilityMatrix.*;

public class VideoCapabilityMatrixTest {
    private static final int M30 = 2, M60 = 3, M120 = 6;

    @Test public void apvAtEightK60SwitchesToHevcWhenFpsChosen() {
        Result r = VideoCapabilityMatrix.resolve(true, Codec.APV, M60, Changed.FPS);
        assertEquals(Codec.HEVC, r.codec);
        assertEquals(M60, r.fpsMode);
        assertFalse(r.notices.isEmpty());
    }

    @Test public void choosingApvAt60DropsFpsTo30() {
        Result r = VideoCapabilityMatrix.resolve(true, Codec.APV, M60, Changed.CODEC);
        assertEquals(Codec.APV, r.codec);
        assertEquals(M30, r.fpsMode);
    }

    @Test public void avcSwitchesToHevcAtEightK() {
        assertEquals(Codec.HEVC, VideoCapabilityMatrix.resolve(true, Codec.AVC, M30, Changed.RESOLUTION).codec);
    }

    @Test public void impossibleRatesAreRejectedAndClamped() {
        assertFalse(VideoCapabilityMatrix.supported(true, Codec.APV, 60));
        assertFalse(VideoCapabilityMatrix.supported(true, Codec.AVC, 24));
        assertTrue(VideoCapabilityMatrix.supported(true, Codec.HEVC, 60));
        assertEquals(M60, VideoCapabilityMatrix.resolve(true, Codec.HEVC, M120, Changed.FPS).fpsMode);
    }

    @Test public void nonEightKIsUntouched() {
        Result r = VideoCapabilityMatrix.resolve(false, Codec.APV, M120, Changed.FPS);
        assertEquals(M120, r.fpsMode);
        assertTrue(r.notices.isEmpty());
    }

    @Test public void oversizeStoredResolutionIsClampedToEightK() {
        assertEquals("7680x4320", VideoCodecSupport.clampVideoResolution("10240x5760"));
        assertEquals("7680x4320", VideoCodecSupport.clampVideoResolution("4320x10240"));
        assertEquals("8192x4320", VideoCodecSupport.clampVideoResolution("8192x4320"));
        assertEquals("3840x2160", VideoCodecSupport.clampVideoResolution("3840x2160"));
        assertEquals("7680x4320-forced-50", VideoCodecSupport.clampVideoResolution("7680x4320-forced-50"));
    }
}
