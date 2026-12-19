package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.*;

import android.media.MediaCodecInfo;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class VideoCodecOptionsTest {
    static final VideoCodecOptions.Encoder AVC = new VideoCodecOptions.Encoder("video/avc", new int[]{1}, 120_000_000);
    static final VideoCodecOptions.Encoder HEVC = new VideoCodecOptions.Encoder("video/hevc",
            new int[]{MediaCodecInfo.CodecProfileLevel.HEVCProfileMain, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10},
            200_000_000);
    static final VideoCodecOptions.Encoder APV = new VideoCodecOptions.Encoder("video/apv", new int[]{1}, Integer.MAX_VALUE);

    static String ids(List<VideoCodecOptions.Choice> c) {
        StringBuilder s = new StringBuilder();
        for (VideoCodecOptions.Choice x : c) s.append(x.id).append(',');
        return s.toString();
    }

    @Test public void apvHiddenWhenNoEncoder() {
        assertEquals("avc,hevc,hevc10,", ids(VideoCodecOptions.codecs(Arrays.asList(AVC, HEVC))));
    }

    @Test public void apvListedButDisabledUntilRecordable() {
        List<VideoCodecOptions.Choice> c = VideoCodecOptions.codecs(Arrays.asList(AVC, HEVC, APV));
        assertEquals("avc,hevc,hevc10,apv,", ids(c));
        assertTrue(c.get(3).enabled);
    }

    @Test public void tenBitHevcOnlyWithMain10() {
        VideoCodecOptions.Encoder main = new VideoCodecOptions.Encoder("video/hevc", new int[]{1}, 50_000_000);
        assertEquals("hevc,", ids(VideoCodecOptions.codecs(Arrays.asList(main))));
    }

    @Test public void tenBitSupportFollowsMain10() {
        assertTrue(VideoCodecOptions.supportsTenBit(Arrays.asList(AVC, HEVC)));
        assertFalse(VideoCodecOptions.supportsTenBit(Arrays.asList(AVC)));
    }

    @Test public void bitrateStepsClampedToCodecMax() {
        List<Integer> s = VideoCodecOptions.bitrateStepsMbps(Arrays.asList(AVC, HEVC), "video/avc");
        assertEquals(0, (int) s.get(0));
        assertEquals(100, (int) s.get(s.size() - 1));
        assertTrue(VideoCodecOptions.bitrateStepsMbps(Arrays.asList(AVC, HEVC), "video/hevc").contains(200));
    }

    @org.junit.Test
    public void apvAutoBitrateScalesWithPixelsAndFps() {
        assertEquals(400, VideoCodecOptions.apvAutoBitrateMbps(3840, 2160, 30), 5);
        assertEquals(2 * VideoCodecOptions.apvAutoBitrateMbps(3840, 2160, 30), VideoCodecOptions.apvAutoBitrateMbps(3840, 2160, 60), 1);
        int k8 = VideoCodecOptions.apvAutoBitrateMbps(7680, 4320, 30);
        assertTrue(k8 >= 1000 && k8 <= 1600);
    }
}
