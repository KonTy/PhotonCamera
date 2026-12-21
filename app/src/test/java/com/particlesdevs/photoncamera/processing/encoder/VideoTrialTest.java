package com.particlesdevs.photoncamera.processing.encoder;

import org.junit.Test;
import static org.junit.Assert.*;

public class VideoTrialTest {
    @Test public void exactRequestsAreNotRoundedIntoTheProductionMenu() {
        VideoTrial apv = VideoTrial.parse("7680x4320:60:apv:hdr10:200:preview");
        assertEquals(60, apv.fps());
        assertEquals(200, apv.mbps());
        assertEquals(120, VideoTrial.parse("3840x2160:120:hevc:sdr10:200:preview").fps());
    }

    @Test public void onlyCataloguedRegularCombinationsAreAccepted() {
        for (String spec : new String[]{"7680x4320:60:apv:sdr8:200:preview", "10240x5760:30:apv:sdr10:200:preview",
                "3840x2160:120:hevc:sdr10:200:chs", "3840x2160:30:avc:hdr10:200:preview",
                "3840x2160:30:hevc:sdr10:200:recordOnly", "3840x2160:30:hevc:sdr10:-1:preview"})
            assertThrows(IllegalArgumentException.class, () -> VideoTrial.parse(spec));
    }
}
