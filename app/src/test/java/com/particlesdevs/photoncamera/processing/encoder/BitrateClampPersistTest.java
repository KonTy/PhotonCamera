package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BitrateClampPersistTest {
    @Test public void autoBitrateIsNeverOverwrittenByClamp() {
        assertFalse(VideoCodecSupport.persistsClampedBitrate(true));
        assertTrue(VideoCodecSupport.persistsClampedBitrate(false));
    }
}
