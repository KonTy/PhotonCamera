package com.particlesdevs.photoncamera.processing.panorama;

import java.nio.charset.StandardCharsets;

import org.junit.Test;

import static org.junit.Assert.*;

public class XmpGPanoTest {
    @Test public void packetDescribesAConsistentCroppedEquirectangularPanorama() {
        String packet = XmpGPano.buildPacket(4000, 1000, 180d, 270d, 5d);

        assertTrue(packet.contains("CroppedAreaImageWidthPixels=\"4000\""));
        assertTrue(packet.contains("CroppedAreaImageHeightPixels=\"1000\""));
        assertTrue(packet.contains("FullPanoWidthPixels=\"8000\""));
        assertTrue(packet.contains("FullPanoHeightPixels=\"4000\""));
        assertTrue(packet.contains("CroppedAreaLeftPixels=\"2000\""));
        assertTrue(packet.contains("PoseHeadingDegrees=\"270.0\""));
    }

    @Test public void xmpIsInsertedAsApp1WithoutChangingJpegPixels() {
        byte[] jpeg = new byte[]{(byte) 0xff, (byte) 0xd8, 1, 2, 3,
                (byte) 0xff, (byte) 0xd9};
        String packet = XmpGPano.buildPacket(320, 120, 90d, 45d, 0d);

        byte[] tagged = XmpGPano.insert(jpeg, packet);
        String bytes = new String(tagged, StandardCharsets.ISO_8859_1);

        assertEquals(0xff, tagged[0] & 0xff);
        assertEquals(0xd8, tagged[1] & 0xff);
        assertEquals(0xff, tagged[2] & 0xff);
        assertEquals(0xe1, tagged[3] & 0xff);
        assertTrue(bytes.contains("http://ns.adobe.com/xap/1.0/"));
        assertEquals(jpeg[jpeg.length - 2], tagged[tagged.length - 2]);
        assertEquals(jpeg[jpeg.length - 1], tagged[tagged.length - 1]);
    }

    @Test public void exactPacketCarriesMeasuredOffsetsAndNoCompassClaim() {
        String packet = XmpGPano.buildExactPacket(3000, 900, 8000, 4000, 1200, 1500);
        assertTrue(packet.contains("CroppedAreaLeftPixels=\"1200\""));
        assertTrue(packet.contains("CroppedAreaTopPixels=\"1500\""));
        assertTrue(packet.contains("FullPanoWidthPixels=\"8000\""));
        assertFalse(packet.contains("PoseHeadingDegrees"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void placementOutsideTheSphereIsRefused() {
        XmpGPano.buildExactPacket(3000, 900, 8000, 4000, 5500, 1500);
    }
}
