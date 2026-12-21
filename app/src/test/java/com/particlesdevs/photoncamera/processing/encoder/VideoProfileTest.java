package com.particlesdevs.photoncamera.processing.encoder;

import static com.particlesdevs.photoncamera.processing.encoder.VideoProfile.Evidence.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class VideoProfileTest {
    private final VideoProfile phone = GeneratedVideoProfiles.forModel("PMA110");
    private final VideoProfile other = GeneratedVideoProfiles.forModel("unlisted");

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

    @Test public void frameLimitIsDeviceSpecificAndRespectsCameraPeriod() {
        assertEquals(30, phone.framingRate("4080x3064",60,16666667));
        assertEquals(60, other.framingRate("4080x3064",60,16666667));
        assertEquals(25, other.framingRate("4080x3064",60,40000000));
        assertEquals(0, other.framingRate("4080x3064",60,100000000));
        assertEquals(24, phone.framingRate("4080x3064",24,33333333));
    }
}
