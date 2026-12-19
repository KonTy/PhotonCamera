package com.particlesdevs.photoncamera.ui.camera.data;

import static org.junit.Assert.assertEquals;

import android.hardware.camera2.CameraCharacteristics;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

public class NightMainLensTest {
    private static CameraLensData lens(String id, int facing, float fl35) {
        CameraLensData d = new CameraLensData(id);
        d.setFacing(facing);
        d.setCamera35mmFocalLength(fl35);
        return d;
    }

    private static Map<String, CameraLensData> map() {
        Map<String, CameraLensData> m = new LinkedHashMap<>();
        m.put("1", lens("1", CameraCharacteristics.LENS_FACING_FRONT, 24f));
        m.put("3", lens("3", CameraCharacteristics.LENS_FACING_BACK, 14f));
        m.put("2", lens("2", CameraCharacteristics.LENS_FACING_BACK, 24f));
        m.put("4", lens("4", CameraCharacteristics.LENS_FACING_BACK, 70f));
        m.put("5", lens("5", CameraCharacteristics.LENS_FACING_BACK, 230f));
        return m;
    }

    @Test
    public void ultrawideAndTeleMoveToMain() {
        assertEquals("2", NightMainLens.forNight(map(), "3"));
        assertEquals("2", NightMainLens.forNight(map(), "5"));
        assertEquals("2", NightMainLens.forNight(map(), "2"));
    }

    @Test
    public void frontCameraIsLeftAlone() {
        assertEquals("1", NightMainLens.forNight(map(), "1"));
    }
}
