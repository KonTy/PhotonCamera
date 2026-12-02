package com.particlesdevs.photoncamera.control;

import org.junit.Test;
import static org.junit.Assert.*;

public class LandscapeFocusMappingTest {
    @Test public void existingCaptureOrientationAgreesWithHandheldDisplayPosesBeforeBeingPinned() {
        Gravity gravity = new Gravity(org.mockito.Mockito.mock(android.hardware.SensorManager.class));
        float[][] poses = {{0, 9.81f, 0}, {9.81f, 0, 0}, {0, -9.81f, 0}, {-9.81f, 0, 0}};
        int[] displays = {0, 1, 2, 3};
        for (int sensor : new int[]{90, 270}) {
            for (int index = 0; index < poses.length; index++) {
                gravity.mGravity = poses[index];
                assertEquals(gravity.getRotation(), Gravity.rotationForDisplay(displays[index]));
                assertEquals((sensor - displays[index] * 90 + 360) % 360, gravity.getCameraRotation(sensor));
            }
        }
    }

    @Test public void actualShaderMappingAndTouchInverseAgreeForBothLensesAndAllDisplayRotations() {
        float[] texture = {1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1};
        for (int sensor : new int[]{90, 270}) {
            for (int display = 0; display < 4; display++) {
                for (boolean front : new boolean[]{false, true}) {
                    int rotation = (sensor + 90 + display * 90) % 360;
                    int width = display % 2 == 0 ? 300 : 400;
                    int height = display % 2 == 0 ? 400 : 300;
                    SubjectFrameMapping mapping = new SubjectFrameMapping(10, 20, width, height,
                            0, 0, width, height, rotation, front, texture);
                    assertTrue(mapping.valid());
                    for (float u : new float[]{.2f, .5f, .8f}) {
                        for (float v : new float[]{.2f, .5f, .8f}) {
                            double[] sensorPoint = mapping.sensorPoint(u * width, v * height,
                                    new TappedSubjectTracker.Box(100, 200, 4100, 3200), 4000, 3000);
                            assertNotNull(sensorPoint);
                            int[] touch = TouchFocus.mapTapToCrop(u * width, v * height, width, height,
                                    100, 200, 4000, 3000, sensor, Gravity.rotationForDisplay(display), front);
                            assertNotNull(touch);
                            assertEquals(sensorPoint[0], touch[0] + touch[2] / 2.0, 1);
                            assertEquals(sensorPoint[1], touch[1] + touch[2] / 2.0, 1);
                        }
                    }
                }
            }
        }
    }
}
