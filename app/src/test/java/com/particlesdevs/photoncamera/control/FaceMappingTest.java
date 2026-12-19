package com.particlesdevs.photoncamera.control;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FaceMappingTest {
    @Test public void invertsTapMapping() {
        int[][] cases = {{90, 90, 0}, {90, 0, 0}, {270, 90, 1}, {90, 180, 1}, {0, 270, 0}};
        for (int[] c : cases) {
            int[] tap = TouchFocus.mapTapToCrop(900f, 300f, 1600, 900, 100, 50, 4000, 3000, c[0], c[1], c[2] == 1);
            // tap region is clamped; use its centre only when unclamped (large crop, mid view)
            float[] out = new float[4];
            int cx = tap[0] + tap[2] / 2, cy = tap[1] + tap[2] / 2;
            assertTrue(FaceMapping.sensorToView(cx - 1, cy - 1, cx + 1, cy + 1, 100, 50, 4000, 3000,
                    1600, 900, c[0], c[1], c[2] == 1, out));
            assertEquals(900f, (out[0] + out[2]) / 2f, 3f);
            assertEquals(300f, (out[1] + out[3]) / 2f, 3f);
        }
    }

    @Test public void rejectsBadGeometry() {
        assertTrue(!FaceMapping.sensorToView(0, 0, 1, 1, 0, 0, 0, 10, 100, 100, 90, 90, false, new float[4]));
    }

    @Test public void estimatedEyeIsInUpperFace() {
        float[] c = new float[2];
        FaceMapping.estimateEye(new float[]{100, 100, 200, 240}, true, c);
        assertEquals(130f, c[0], 0.01f);
        assertEquals(156f, c[1], 0.01f);
    }
}
