package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.io.File;
import org.junit.Test;

public class ApvSoundCopyTest {
    @Test public void headerDescribesStereoLcAt48kHz() {
        // 100-byte unit: frame length 107, AAC LC, frequency index 3, two channels.
        assertArrayEquals(new byte[]{(byte) 0xff, (byte) 0xf1, 0x4c, (byte) 0x80, 0x0d, 0x7f, (byte) 0xfc},
                ApvRecorder.adtsHeader(100, 2));
    }

    @Test public void copyIsNamedAfterItsVideo() {
        assertEquals(new File("/app/VID_1.aac"),
                ApvRecorder.soundCopyFor(new File("/app"), new File("/dcim/VID_1.mp4")));
    }
}
