package com.particlesdevs.photoncamera.processing.encoder;

import static com.particlesdevs.photoncamera.processing.encoder.VideoProfile.Evidence.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class VideoProfileTest {
    private final VideoProfile phone = GeneratedVideoProfiles.forModel("PMA110");
    private final VideoProfile other = GeneratedVideoProfiles.forModel("unlisted");

    @Test public void measuredApvHdrNeverAssumesPreviewOrAQuieterBitrate() {
        String fw = phone.firmware();
        VideoTrial route = phone.measuredRoute(fw, "2", "7680x4320", 60, "apv", "hdr10", 100);
        assertNotNull(route);
        assertTrue(route.recordOnly());
        assertEquals(200, route.mbps());
        assertEquals(route, VideoTrial.parse(route.spec()));
        assertFalse(phone.measured(fw, "2", "7680x4320", 60, "apv", "hdr10", false, 200));
        assertNull(phone.measuredRoute(fw, "2", "3840x2160", 120, "apv", "hdr10", 200));
        assertNull(phone.measuredRoute("different", "2", "7680x4320", 60, "apv", "hdr10", 200));
        assertNull(phone.measuredRoute(fw, "4", "7680x4320", 60, "apv", "hdr10", 200));
        assertNotNull(phone.measuredRoute(fw, "4", "7680x4320", 60, "apv", "sdr10", 200));
        assertTrue(phone.measuredRoute(fw, "4", "7680x4320", 30, "apv", "hdr10", 200).recordOnly());
    }

    @Test public void failureWinsOnlyForMatchingFirmwareLensBitrateAndRoute() {
        String fw = phone.firmware();
        assertEquals(FAILED, phone.evidence(fw,"4","7680x4320",60,"hevc","sdr10",false,50000000));
        assertEquals(SUPPORTED, phone.evidence(fw,"4","7680x4320",60,"hevc","sdr10",false,100000000));
        assertEquals(SUPPORTED, phone.evidence(fw,"2","7680x4320",60,"hevc","sdr10",false,50000000));
        assertEquals(UNKNOWN, phone.evidence(fw,"2","7680x4320",60,"avc","sdr10",false,50000000));
        assertEquals(UNKNOWN, phone.evidence(fw,"4","7680x4320",60,"hevc","sdr10",true,50000000));
        assertEquals(UNKNOWN, phone.evidence("other","4","7680x4320",60,"hevc","sdr10",false,50000000));
        assertEquals(UNKNOWN, other.evidence(fw,"4","7680x4320",60,"hevc","sdr10",false,50000000));
        assertFalse(other.allowUnlistedEightK());
    }

    @Test public void sameRequestedFpsDoesNotImplySamePreviewOrColorSupport() {
        String fw = phone.firmware();
        VideoTrial live = phone.measuredRoute(fw,"2","3840x2160",60,"apv","hdr10",200);
        assertNotNull(live);
        assertFalse(live.recordOnly());
        assertTrue(phone.measured(fw,"2","3840x2160",60,"hevc","sdr10",false,200));
        assertFalse(phone.measured(fw,"2","3840x2160",60,"hevc","hdr10",false,200));
        assertFalse(phone.measured(fw,"2","3840x2160",120,"hevc","sdr10",false,200));
        assertTrue(phone.measured(fw,"2","4080x3064",60,"hevc","sdr10",false,200));
        assertFalse(phone.measured(fw,"3","4080x3064",60,"hevc","sdr10",false,200));
    }

    @Test public void frameLimitIsDeviceSpecificAndRespectsCameraPeriod() {
        assertEquals(30, phone.framingRate("4080x3064",60,16666667));
        assertEquals(60, other.framingRate("4080x3064",60,16666667));
        assertEquals(25, other.framingRate("4080x3064",60,40000000));
        assertEquals(0, other.framingRate("4080x3064",60,100000000));
        assertEquals(24, phone.framingRate("4080x3064",24,33333333));
    }
}
