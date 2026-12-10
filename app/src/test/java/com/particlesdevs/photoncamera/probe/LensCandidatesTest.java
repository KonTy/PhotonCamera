package com.particlesdevs.photoncamera.probe;

import static org.junit.Assert.*;

import android.graphics.ImageFormat;
import android.util.Size;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class LensCandidatesTest {
    private static Size[] sizes(int format) {
        if (format == ImageFormat.YUV_420_888) return new Size[]{new Size(320, 240), new Size(640, 480), new Size(1280, 720), new Size(4000, 3000)};
        if (format == ImageFormat.PRIVATE) return new Size[]{new Size(1920, 1080)};
        if (format == ImageFormat.RAW_SENSOR) return new Size[]{new Size(4080, 3064)};
        return null;
    }

    @Test public void triesSmallAndHdPerFormatThenRaw() {
        List<DeviceProbes.Candidate> c = DeviceProbes.candidates(LensCandidatesTest::sizes);
        assertEquals(ImageFormat.YUV_420_888, c.get(0).format);
        assertEquals(new Size(640, 480), c.get(0).size);
        assertEquals(new Size(1280, 720), c.get(1).size);
        assertEquals(ImageFormat.PRIVATE, c.get(2).format);
        assertEquals(ImageFormat.RAW_SENSOR, c.get(3).format);
        assertTrue(c.size() <= 5);
    }

    @Test public void rawOnlyLensStillGetsACandidate() {
        List<DeviceProbes.Candidate> c = DeviceProbes.candidates(
                f -> f == ImageFormat.RAW_SENSOR ? new Size[]{new Size(2000, 1500)} : null);
        assertEquals(1, c.size());
        assertEquals(ImageFormat.RAW_SENSOR, c.get(0).format);
    }

    @Test public void noOutputsMeansNoCandidates() {
        assertTrue(DeviceProbes.candidates(f -> null).isEmpty());
    }
}
