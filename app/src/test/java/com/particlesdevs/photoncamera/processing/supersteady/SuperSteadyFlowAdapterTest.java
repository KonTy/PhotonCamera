package com.particlesdevs.photoncamera.processing.supersteady;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SuperSteadyFlowAdapterTest {
    @Test
    public void denseFlowIsReducedToBoundedGlobalMotionEvidence() {
        int width = 64;
        int height = 48;
        FloatBuffer flow = ByteBuffer.allocateDirect(width * height * 2 * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        double expectedRotation = 0.004;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double px = x - width * 0.5;
                double py = y - height * 0.5;
                flow.put((float) (3.25 - expectedRotation * py));
                flow.put((float) (-1.75 + expectedRotation * px));
            }
        }
        flow.rewind();

        SuperSteadyMotion.OpticalFlow result =
                SuperSteadyFlowAdapter.summarize(
                        flow,
                        width,
                        height,
                        SuperSteadyTestFixtures.CLOCK_DOMAIN,
                        1L,
                        0L,
                        1234L,
                        0L,
                        "bounded-test-flow");

        assertEquals(3.25, result.translationToReferencePixelsX, 0.05);
        assertEquals(-1.75, result.translationToReferencePixelsY, 0.05);
        assertEquals(expectedRotation, result.rotationToReferenceRad, 0.001);
        assertTrue(result.confidence >= 0.95);
        assertTrue(result.inlierRatio >= 0.95);
        assertEquals(width, result.fieldWidth);
        assertEquals(height, result.fieldHeight);
        assertEquals(1234L, result.timestampNs);
        assertEquals(0L, result.referenceTimestampNs);
        assertEquals(1L, result.frameSequence);
        assertEquals(0L, result.referenceFrameSequence);
        assertEquals(SuperSteadyTestFixtures.CLOCK_DOMAIN, result.timestampDomain);
    }
}
