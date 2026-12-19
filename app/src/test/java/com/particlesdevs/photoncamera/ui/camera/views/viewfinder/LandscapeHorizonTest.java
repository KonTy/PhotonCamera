package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.app.Application;
import android.graphics.Canvas;
import android.graphics.Paint;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class LandscapeHorizonTest {
    @Test public void actualHorizonReframesSensorRollAndKeepsReferenceHorizontalInBothLandscapeDirections() {
        HorizonIndicatorView horizon = new HorizonIndicatorView(RuntimeEnvironment.getApplication(), null);
        horizon.layout(0, 0, 360, 240);
        horizon.setVisible(true);
        for (int rotation : new int[]{0, 1, 3, 0}) {
            horizon.updateDisplayRotation(rotation);
            float sensorRoll = rotation == 3 ? -90f : rotation * 90f;
            for (float tilt : new float[]{0f, 10f, -10f}) {
                horizon.updateAngles(sensorRoll + tilt, 0, 0);
                Canvas canvas = mock(Canvas.class);
                horizon.onDraw(canvas);
                verify(canvas).rotate(eq(tilt == 0 ? 0f : -tilt), eq(180f), eq(120f));
                verify(canvas).drawLine(eq(160f), eq(120f), eq(200f), eq(120f), any(Paint.class));
                verify(canvas, times(1)).rotate(anyFloat(), anyFloat(), anyFloat());
            }
        }
    }
}
