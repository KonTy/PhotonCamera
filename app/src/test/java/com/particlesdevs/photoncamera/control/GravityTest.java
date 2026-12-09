package com.particlesdevs.photoncamera.control;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;

import android.hardware.SensorManager;

import org.junit.Test;

public class GravityTest {
    private static Gravity gravity(float x, float y, float z) {
        Gravity g = new Gravity(mock(SensorManager.class));
        g.mGravity = new float[]{x, y, z};
        return g;
    }

    @Test
    public void captureRotationFollowsPhysicalPoseForRearSensor() {
        assertEquals(90, gravity(0, 9.8f, 0).getCameraRotation(90));
        assertEquals(0, gravity(9.8f, 0, 0).getCameraRotation(90));
        assertEquals(180, gravity(-9.8f, 0, 0).getCameraRotation(90));
        assertEquals(270, gravity(0, -9.8f, 0).getCameraRotation(90));
    }
}
