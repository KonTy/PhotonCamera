package com.particlesdevs.photoncamera.ui.camera.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.hardware.camera2.CameraCharacteristics;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

public class TimelapseModeGateTest {
    private static Map<String, CameraLensData> lenses() {
        Map<String, CameraLensData> m = new LinkedHashMap<>();
        String[] ids = {"3", "2", "4"};
        float[] fl = {14f, 24f, 70f};
        for (int i = 0; i < ids.length; i++) {
            CameraLensData d = new CameraLensData(ids[i]);
            d.setFacing(CameraCharacteristics.LENS_FACING_BACK);
            d.setCamera35mmFocalLength(fl[i]);
            m.put(ids[i], d);
        }
        return m;
    }

    @Test
    public void mainLensJpegNeedsNoChange() {
        assertTrue(TimelapseModeGate.plan(lenses(), "2", false).isEmpty());
    }

    @Test
    public void ultrawideAsksForMainLens() {
        TimelapseModeGate.Plan plan = TimelapseModeGate.plan(lenses(), "3", false);
        assertEquals("2", plan.lensId);
        assertFalse(plan.switchFormat);
        assertTrue(plan.message().contains("main back camera"));
    }

    @Test
    public void rawOnlyAsksForRawPlusJpeg() {
        TimelapseModeGate.Plan plan = TimelapseModeGate.plan(lenses(), "2", true);
        assertNull(plan.lensId);
        assertTrue(plan.switchFormat);
        assertTrue(plan.message().contains("RAW + JPEG"));
    }
}
